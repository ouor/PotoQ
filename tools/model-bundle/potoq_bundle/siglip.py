"""SigLIP2 변환: 가중치 접기(무손실)와 텍스트 임베딩 표 분리(행별 int8).

스파이크 fold_weights.py / make_text_split.py 를 정리한 것이다(ADR-0002). 결과는 PC ORT CPU 에서
원본과 비트 동일(접기), 표 분리 u16 경로 비트 동일, int8 표 코사인 ≥ 0.999 를 verify 단계가 확인한다.
"""
from __future__ import annotations

from pathlib import Path

import numpy as np
import onnx
from onnx import TensorProto, helper
from onnx import numpy_helper as nh


def _save(m: onnx.ModelProto, dst: Path) -> None:
    dst.parent.mkdir(parents=True, exist_ok=True)
    data = dst.with_suffix(".data")
    if data.exists():
        data.unlink()  # onnx.save 는 외부 데이터 파일에 이어 쓴다
    onnx.save(m, str(dst), save_as_external_data=True, all_tensors_to_one_file=True,
              location=data.name, size_threshold=1024)


def fold_weights(m: onnx.ModelProto) -> tuple[int, int]:
    """입력이 initializer 인 QuantizeLinear 를 미리 계산해 정수 initializer 로 바꾼다. (접은 수, 지운 float 수)"""
    g = m.graph
    init = {t.name: t for t in g.initializer}
    consumers: dict[str, list] = {}
    for n in g.node:
        for i in n.input:
            consumers.setdefault(i, []).append(n)

    remove, new_inits, drop = [], [], set()
    for n in g.node:
        if n.op_type != "QuantizeLinear" or n.input[0] not in init:
            continue
        w = nh.to_array(init[n.input[0]]).astype(np.float32)
        s = nh.to_array(init[n.input[1]]).astype(np.float32)
        zp = nh.to_array(init[n.input[2]])
        axis = next((a.i for a in n.attribute if a.name == "axis"), 1)
        if s.ndim == 1 and s.size > 1:
            shape = [1] * w.ndim
            shape[axis] = s.size
            s_b, zp_b = s.reshape(shape), zp.astype(np.int64).reshape(shape)
        else:
            s_b, zp_b = s, zp.astype(np.int64)
        info = np.iinfo(zp.dtype)
        # ONNX QuantizeLinear: saturate(round_half_to_even(x / scale) + zero_point)
        q = np.clip(np.rint(w / s_b) + zp_b, info.min, info.max).astype(zp.dtype)
        new_inits.append(nh.from_array(q, n.output[0]))
        remove.append(n)
        if all(c is n for c in consumers.get(n.input[0], [])):
            drop.add(n.input[0])

    for n in remove:
        g.node.remove(n)
    keep = [t for t in g.initializer if t.name not in drop]
    del g.initializer[:]
    g.initializer.extend(keep + new_inits)
    onnx.checker.check_model(m, full_check=False)
    return len(remove), len(drop)


def build_image_encoder(src_onnx: Path, dst_onnx: Path) -> str:
    m = onnx.load(str(src_onnx), load_external_data=True)
    n, d = fold_weights(m)
    _save(m, dst_onnx)
    return f"image: folded {n} Q nodes, dropped {d} float inits"


def build_text_encoder(src_onnx: Path, out_dir: Path, work_dir: Path) -> tuple[str, float, int]:
    """접기 → 표 분리. 반환: (요약, u16 scale, u16 zero point).

    접은 그래프는 DQ(표 u16) → Gather(input_ids) → Q → … 이고, 표의 DQ 와 Gather 뒤 Q 가 같은 scale/zp 를 쓴다.
    그래서 Q 출력(= 양자화된 임베딩 [1,64,768] uint16)을 그래프 입력으로 바꾸면 무손실로 표를 밖으로 뺄 수 있다.
    검증용 u16 원본 표는 work_dir 에 둔다(묶음에 넣지 않음).
    """
    m = onnx.load(str(src_onnx), load_external_data=True)
    n, d = fold_weights(m)
    g = m.graph
    init = {t.name: t for t in g.initializer}
    gather = next(x for x in g.node if x.op_type == "Gather" and x.input[1] == "input_ids")
    dq_table = next(x for x in g.node if x.output[0] == gather.input[0])
    q_emb = next(x for x in g.node if x.op_type == "QuantizeLinear" and x.input[0] == gather.output[0])
    assert dq_table.op_type == "DequantizeLinear"
    assert q_emb.input[1] == dq_table.input[1] and q_emb.input[2] == dq_table.input[2], "same qparams expected"
    table_q = nh.to_array(init[dq_table.input[0]])         # uint16 [256000, 768]
    scale = float(nh.to_array(init[dq_table.input[1]]))
    zp = int(nh.to_array(init[dq_table.input[2]]))
    assert table_q.dtype == np.uint16 and table_q.shape == (256000, 768), table_q.shape

    for x in (gather, dq_table, q_emb):
        g.node.remove(x)
    keep = [t for t in g.initializer if t.name != dq_table.input[0]]
    del g.initializer[:]
    g.initializer.extend(keep)
    del g.input[:]
    g.input.append(helper.make_tensor_value_info(q_emb.output[0], TensorProto.UINT16, [1, 64, 768]))
    onnx.checker.check_model(m, full_check=False)
    _save(m, out_dir / "text_encoder_body.onnx")

    work_dir.mkdir(parents=True, exist_ok=True)
    table_q.tofile(work_dir / "token_embed_u16.bin")
    # 행별 대칭 int8: 실수값 = (u16 - zp) * scale
    real = (table_q.astype(np.float32) - zp) * scale
    row_max = np.abs(real).max(axis=1, keepdims=True)
    row_scale = np.where(row_max > 0, row_max / 127.0, 1.0).astype(np.float32)
    q8 = np.clip(np.rint(real / row_scale), -127, 127).astype(np.int8)
    q8.tofile(out_dir / "token_embed_i8.bin")
    row_scale.astype("<f4").tofile(out_dir / "token_embed_i8_scale.f32")
    return f"text: folded {n} Q nodes, dropped {d}; table {table_q.shape} u16 scale={scale!r} zp={zp}", scale, zp
