"""PP-OCRv5 mobile det + korean rec 를 기기용으로 고정한다(ADR-0004).

- det: 입력 [1,3,960,960] 고정. 동적 크기 det 는 ORT 메모리 아레나가 커지고 QNN 이 동적 크기를 못 받는다.
- rec: 입력 [1,3,48,rec_width]. 폭만 이름 있는 기호 차원(rec_width)으로 남기고, 앱이 세션마다
  `setSymbolicDimensionValue("rec_width", 320|640|1280)` 으로 고정한다(버킷마다 컨텍스트 하나, 파일은 하나).
- 사전: inference.yml 의 character_dict → 한 줄 한 글자. 줄 k(0부터) = 클래스 k+1(0 = CTC blank).
  PaddleOCR 규칙대로 맨 끝에 공백 한 글자 줄이 있다(읽을 때 trim 금지).
"""
from __future__ import annotations

from pathlib import Path

import onnx
import yaml

from .common import OCR_DET_SIZE, OCR_REC_HEIGHT, OCR_REC_WIDTH_DIM


def _set_dims(m: onnx.ModelProto, dims: list) -> None:
    for d, v in zip(m.graph.input[0].type.tensor_type.shape.dim, dims):
        if isinstance(v, int):
            d.ClearField("dim_param")
            d.dim_value = v
        elif v is not None:
            d.ClearField("dim_value")
            d.dim_param = v


def build_det(src: Path, dst: Path) -> str:
    m = onnx.load(str(src))
    _set_dims(m, [1, 3, OCR_DET_SIZE, OCR_DET_SIZE])
    onnx.checker.check_model(m)
    dst.parent.mkdir(parents=True, exist_ok=True)
    onnx.save(m, str(dst))
    return f"det: input fixed 1x3x{OCR_DET_SIZE}x{OCR_DET_SIZE}"


def build_rec(src: Path, yml: Path, dst: Path, dict_dst: Path) -> str:
    m = onnx.load(str(src))
    _set_dims(m, [1, 3, OCR_REC_HEIGHT, OCR_REC_WIDTH_DIM])
    onnx.checker.check_model(m)
    classes = m.graph.output[0].type.tensor_type.shape.dim[2].dim_value
    with open(yml, encoding="utf-8") as f:
        chars = yaml.safe_load(f)["PostProcess"]["character_dict"]
    chars = [str(c) for c in chars] + [" "]
    assert len(chars) + 1 == classes, (len(chars), classes)
    assert all("\n" not in c and len(c) == 1 for c in chars), [c for c in chars if len(c) != 1][:5]
    dst.parent.mkdir(parents=True, exist_ok=True)
    onnx.save(m, str(dst))
    with open(dict_dst, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(chars) + "\n")
    return f"rec: input 1x3x{OCR_REC_HEIGHT}x{OCR_REC_WIDTH_DIM}, classes {classes} (dict {len(chars)} + blank)"
