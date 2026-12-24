"""공통 도구: 경로, 해시, 상수. 상수는 앱 코드(:core:ml SiglipSpec)와 같아야 한다."""
from __future__ import annotations

import hashlib
import json
import os
from pathlib import Path

REPO = Path(__file__).resolve().parents[3]
TOOL = Path(__file__).resolve().parents[1]

BUNDLE_ID = "potoq-models-v1"

# Qualcomm metadata.json 그대로 (siglip2 v0.70.0 onnx w8a16)
IMG_IN_SCALE = 1.5259021893143654e-05          # uint16 0..65535 ↔ 0..1
IMG_OUT_QP = (1.1815085599664599e-05, 17120)   # (scale, zero point)
TXT_OUT_QP = (1.6052885257522576e-05, 42156)
TOKENS = 64
DIM = 768
VOCAB = 256000

# OCR (ARCHITECTURE 2.4)
OCR_DET_SIZE = 960
OCR_REC_HEIGHT = 48
OCR_REC_WIDTH_DIM = "rec_width"
OCR_REC_BUCKETS = (320, 640, 1280)


def sha256(path: Path, bufsize: int = 1 << 22) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while chunk := f.read(bufsize):
            h.update(chunk)
    return h.hexdigest()


def load_sources() -> dict:
    with open(TOOL / "sources.json", encoding="utf-8") as f:
        return json.load(f)["sources"]


def write_json(path: Path, obj) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(obj, f, ensure_ascii=False, indent=2)
        f.write("\n")


def rel(p: Path, base: Path) -> str:
    return os.path.relpath(p, base).replace("\\", "/")
