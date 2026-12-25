"""potoq-models v1 묶음을 만든다(ADR-0002, ADR-0010, ARCHITECTURE 2.2).

    uv run --project tools/model-bundle python -I tools/model-bundle/build_bundle.py [--gzip]

입력은 sources.json 의 해시로 고정(fetch_sources.py 로 받기). 출력:
    models/potoq-models-v1/            설치 구조 그대로(adb 주입: scripts/dev/push-models.ps1)
    models/potoq-models-v1.manifest.json   파일별 크기·SHA-256(+ --gzip 이면 압축본 크기·해시)
    models/potoq-models-v1.dist/*.gz   (--gzip) GitHub Releases 에 올릴 파일
    models/potoq-models-v1.dist/SHA256SUMS  (--gzip) 같이 올릴 해시 목록(write_sha256sums.py)
    models/work/                        검증용 중간물(묶음에 안 들어감)
같은 입력이면 같은 해시가 나온다(재현성은 --check-reproducible 로 두 번 만들어 비교).
"""
from __future__ import annotations

import argparse
import gzip
import json
import shutil
import sys
import time
import zipfile
from pathlib import Path

import numpy as np
import onnxruntime as ort
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parent))
from potoq_bundle import ocr, prep, siglip, synth  # noqa: E402
from potoq_bundle.common import (BUNDLE_ID, OCR_REC_WIDTH_DIM, REPO, TOOL, load_sources, rel, sha256,  # noqa: E402
                                 write_json)


def log(msg: str) -> None:
    print(f"[{time.strftime('%H:%M:%S')}] {msg}", flush=True)


def verify_sources() -> dict[str, Path]:
    src = load_sources()
    out: dict[str, Path] = {}
    for key, s in src.items():
        base = REPO / s["local"]
        if s["kind"] == "file":
            if not base.exists():
                sys.exit(f"missing {base}: run fetch_sources.py")
            got = sha256(base)
            if got != s["sha256"]:
                sys.exit(f"sha256 mismatch {base}: {got} != {s['sha256']}")
            out[key] = base
        else:
            for name, want in s["files"].items():
                p = base / name
                if not p.exists():
                    sys.exit(f"missing {p}: run fetch_sources.py")
                if want and sha256(p) != want:
                    sys.exit(f"sha256 mismatch {p}")
            out[key] = base
    log("sources verified")
    return out


def unzip_siglip(zip_path: Path, work: Path) -> Path:
    dst = work / "siglip2-onnx-w8a16"
    marker = dst / ".ok"
    if marker.exists():
        return dst
    shutil.rmtree(dst, ignore_errors=True)
    with zipfile.ZipFile(zip_path) as z:
        z.extractall(dst)
    marker.write_text("ok")
    return dst


def find(root: Path, name: str) -> Path:
    hits = sorted(root.rglob(name))
    if not hits:
        sys.exit(f"{name} not found under {root}")
    return hits[0]


def cpu(path: Path) -> ort.InferenceSession:
    so = ort.SessionOptions()
    so.intra_op_num_threads = 8
    return ort.InferenceSession(str(path), so, providers=["CPUExecutionProvider"])


def make_selftest(out: Path, orig_text: Path, tok_dir: Path, u16_scale: float, u16_zp: int) -> dict:
    """NPU 판정용 자가 시험 자료(ARCHITECTURE 2.1 3단계). 기준 출력은 PC ORT CPU."""
    from transformers import AutoTokenizer

    st = out / "selftest"
    st.mkdir(parents=True, exist_ok=True)
    info: dict = {"format": "little-endian raw tensors; *_ref = PC ORT CPU output", "threshold_cosine": 0.99}

    # 이미지
    im = synth.scene(0)
    x = prep.image_u16(im)
    x.tofile(st / "image_input.u16")
    ref = cpu(out / "siglip2/image_encoder.onnx").run(None, {"image": x})[0]
    ref.astype("<u2").tofile(st / "image_ref.u16")
    info["image"] = {"input": "image_input.u16", "shape": [1, 3, 224, 224], "ref": "image_ref.u16", "ref_shape": [1, 768]}

    # 텍스트: 토크나이저 → int8 표 경로 → embedding_q (앱과 같은 경로)
    q = "a photo of a receipt"
    tok = AutoTokenizer.from_pretrained(str(tok_dir))
    ids = np.array(tok(q.lower(), padding="max_length", max_length=64, truncation=True)["input_ids"], np.int32)
    ids.astype("<i4").tofile(st / "text_ids.i32")
    i8 = np.fromfile(out / "siglip2/token_embed_i8.bin", np.int8).reshape(-1, 768)
    i8s = np.fromfile(out / "siglip2/token_embed_i8_scale.f32", "<f4")
    emb = prep.embedding_q_from_i8(ids, i8, i8s, u16_scale, u16_zp)
    emb.astype("<u2").tofile(st / "text_embedding_q.u16")
    body = cpu(out / "siglip2/text_encoder_body.onnx")
    in_name = body.get_inputs()[0].name
    tref = body.run(None, {in_name: emb})[0]
    tref.astype("<u2").tofile(st / "text_ref.u16")
    # 원본(Qualcomm) 텍스트 인코더와 비교: int8 표 경로 손실
    orig = cpu(orig_text).run(None, {"input_ids": ids[None]})[0]
    cos = float((prep.text_vec(orig) * prep.text_vec(tref)).sum())
    info["text"] = {"query": q, "ids": "text_ids.i32", "input": "text_embedding_q.u16", "input_name": in_name,
                    "shape": [1, 64, 768], "ref": "text_ref.u16", "ref_shape": [1, 768], "cos_vs_original": round(cos, 6)}

    # OCR det / rec
    rc = synth.receipt(960, 960)
    rc.save(st / "ocr_det.png", optimize=False)
    det = cpu(out / "ocr/det.onnx")
    dref = det.run(None, {"x": prep.ocr_det_input(rc)})[0]
    dref.astype("<f4").tofile(st / "ocr_det_ref.f32")
    line = synth.text_line("합계 48,000원", 48, 320)
    line.save(st / "ocr_rec.png", optimize=False)
    so = ort.SessionOptions()
    so.add_free_dimension_override_by_name(OCR_REC_WIDTH_DIM, 320)
    rec = ort.InferenceSession(str(out / "ocr/rec_korean.onnx"), so, providers=["CPUExecutionProvider"])
    rref = rec.run(None, {"x": prep.ocr_rec_input(line)})[0]
    rref.astype("<f4").tofile(st / "ocr_rec_ref.f32")
    info["ocr_det"] = {"input": "ocr_det.png", "shape": [1, 3, 960, 960], "ref": "ocr_det_ref.f32", "ref_shape": list(dref.shape)}
    info["ocr_rec"] = {"input": "ocr_rec.png", "shape": [1, 3, 48, 320], "ref": "ocr_rec_ref.f32", "ref_shape": list(rref.shape),
                       "text": "합계 48,000원"}
    info["font"] = synth.font(10)[1]
    write_json(st / "selftest.json", info)
    log(f"selftest: text int8 path cos vs original = {cos:.5f}")
    return info


def verify_lossless(out: Path, orig_img: Path, orig_text: Path, work: Path, tok_dir: Path, u16_scale: float, u16_zp: int):
    """접기 무손실(비트 동일), 표 분리 u16 무손실, int8 표 코사인."""
    from transformers import AutoTokenizer

    a, b = cpu(orig_img), cpu(out / "siglip2/image_encoder.onnx")
    for i in range(3):
        x = prep.image_u16(synth.scene(i))
        assert np.array_equal(a.run(None, {"image": x})[0], b.run(None, {"image": x})[0]), "image fold not bit-exact"
    log("verify: image fold bit-exact (3 images)")
    tok = AutoTokenizer.from_pretrained(str(tok_dir))
    t_orig, t_body = cpu(orig_text), cpu(out / "siglip2/text_encoder_body.onnx")
    name = t_body.get_inputs()[0].name
    u16 = np.fromfile(work / "token_embed_u16.bin", np.uint16).reshape(-1, 768)
    i8 = np.fromfile(out / "siglip2/token_embed_i8.bin", np.int8).reshape(-1, 768)
    i8s = np.fromfile(out / "siglip2/token_embed_i8_scale.f32", "<f4")
    worst = 1.0
    for q in ["a photo of a rose", "장미", "우유 영수증", "작년 바다에서 찍은 강아지", "ラーメン", "감가상각 회계원리 슬라이드 " * 8]:
        ids = np.array(tok(q.lower(), padding="max_length", max_length=64, truncation=True)["input_ids"], np.int32)
        o = t_orig.run(None, {"input_ids": ids[None]})[0]
        b16 = t_body.run(None, {name: u16[ids][None]})[0]
        assert np.array_equal(o, b16), f"u16 split not bit-exact for {q!r}"
        b8 = t_body.run(None, {name: prep.embedding_q_from_i8(ids, i8, i8s, u16_scale, u16_zp)})[0]
        worst = min(worst, float((prep.text_vec(o) * prep.text_vec(b8)).sum()))
    log(f"verify: text split u16 bit-exact; int8 table worst cos {worst:.5f}")
    assert worst >= 0.999, worst
    return worst


def write_licenses(out: Path) -> None:
    lic = out / "LICENSES"
    lic.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(TOOL / "licenses/APACHE-2.0.txt", lic / "APACHE-2.0.txt")
    shutil.copyfile(TOOL / "licenses/NOTICE.txt", lic / "NOTICE.txt")


def gzip_file(src: Path, dst: Path) -> None:
    dst.parent.mkdir(parents=True, exist_ok=True)
    with open(src, "rb") as fi, open(dst, "wb") as raw:
        # mtime=0, 파일 이름 없음 → 같은 입력이면 같은 바이트(재현성)
        with gzip.GzipFile(filename="", mode="wb", compresslevel=6, fileobj=raw, mtime=0) as fo:
            shutil.copyfileobj(fi, fo, 1 << 22)


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=str(REPO / "models" / BUNDLE_ID))
    ap.add_argument("--gzip", action="store_true", help="GitHub Releases 용 .gz 와 압축 해시도 만든다")
    a = ap.parse_args()
    out = Path(a.out)
    work = REPO / "models" / "work"
    srcs = verify_sources()

    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)
    unz = unzip_siglip(srcs["siglip2_zip"], work)
    orig_img, orig_text = find(unz, "image_encoder.onnx"), find(unz, "text_encoder.onnx")

    log(siglip.build_image_encoder(orig_img, out / "siglip2/image_encoder.onnx"))
    msg, u16_scale, u16_zp = siglip.build_text_encoder(orig_text, out / "siglip2", work)
    log(msg)
    shutil.copyfile(srcs["tokenizer"] / "tokenizer.json", out / "siglip2/tokenizer.json")
    log(ocr.build_det(srcs["ocr_det"] / "inference.onnx", out / "ocr/det.onnx"))
    log(ocr.build_rec(srcs["ocr_rec_korean"] / "inference.onnx", srcs["ocr_rec_korean"] / "inference.yml",
                      out / "ocr/rec_korean.onnx", out / "ocr/rec_korean_dict.txt"))
    write_licenses(out)

    worst = verify_lossless(out, orig_img, orig_text, work, srcs["tokenizer"], u16_scale, u16_zp)
    make_selftest(out, orig_text, srcs["tokenizer"], u16_scale, u16_zp)

    files = []
    dist = REPO / "models" / f"{BUNDLE_ID}.dist"
    for p in sorted(x for x in out.rglob("*") if x.is_file()):
        entry = {"path": rel(p, out), "size": p.stat().st_size, "sha256": sha256(p)}
        if a.gzip:
            gz = dist / (entry["path"].replace("/", "__") + ".gz")
            gzip_file(p, gz)
            entry |= {"compression": "GZIP", "asset": gz.name, "compressedSize": gz.stat().st_size,
                      "compressedSha256": sha256(gz)}
        files.append(entry)
    manifest = {
        "bundleId": BUNDLE_ID,
        "textEmbed": {"u16Scale": u16_scale, "u16ZeroPoint": u16_zp},
        "int8TableWorstCos": round(worst, 6),
        "sources": {k: v.get("sha256") or v.get("revision") for k, v in load_sources().items()},
        "files": files,
        "totalSize": sum(f["size"] for f in files),
    }
    if a.gzip:
        manifest["totalCompressedSize"] = sum(f["compressedSize"] for f in files)
    mpath = REPO / "models" / f"{BUNDLE_ID}.manifest.json"
    write_json(mpath, manifest)
    log(f"bundle {out} total {manifest['totalSize'] / 1e6:.1f} MB, manifest {mpath}")
    if a.gzip:
        from write_sha256sums import write as write_sums
        log(f"release sums {write_sums(mpath, dist)}")
    print(json.dumps({f['path']: f['sha256'][:12] for f in files}, indent=1))


if __name__ == "__main__":
    main()
