"""전처리·후처리 규칙. 앱(:core:ml) 코드와 같은 식이어야 한다 — 바꾸면 양쪽을 함께 바꾼다."""
from __future__ import annotations

import numpy as np
from PIL import Image

from .common import IMG_OUT_QP, TXT_OUT_QP

DET_MEAN = np.array([0.485, 0.456, 0.406], np.float32)  # PaddleOCR det: BGR 순서 채널에 그대로 적용
DET_STD = np.array([0.229, 0.224, 0.225], np.float32)


def image_u16(im: Image.Image) -> np.ndarray:
    """224×224 RGB → [1,3,224,224] uint16. 0..255 → 0..65535 (= v·257, scale 1/65535 와 동일)."""
    assert im.size == (224, 224) and im.mode == "RGB"
    x = np.asarray(im, dtype=np.uint16).transpose(2, 0, 1)[None]
    return (x * 257).astype(np.uint16)


def ocr_det_input(im: Image.Image) -> np.ndarray:
    """960×960 RGB → [1,3,960,960] float32, BGR 채널, (x/255 - mean)/std."""
    bgr = np.asarray(im.convert("RGB"), dtype=np.float32)[:, :, ::-1] / 255.0
    return ((bgr - DET_MEAN) / DET_STD).transpose(2, 0, 1)[None].astype(np.float32)


def ocr_rec_input(im: Image.Image) -> np.ndarray:
    """48×W RGB → [1,3,48,W] float32, BGR 채널, (x/255 - 0.5)/0.5."""
    bgr = np.asarray(im.convert("RGB"), dtype=np.float32)[:, :, ::-1] / 255.0
    return ((bgr - 0.5) / 0.5).transpose(2, 0, 1)[None].astype(np.float32)


def dequant(x: np.ndarray, qp) -> np.ndarray:
    return (x.astype(np.float32) - qp[1]) * qp[0]


def l2(v: np.ndarray) -> np.ndarray:
    return v / np.linalg.norm(v, axis=-1, keepdims=True)


def image_vec(out_u16: np.ndarray) -> np.ndarray:
    return l2(dequant(out_u16, IMG_OUT_QP).reshape(-1, 768))


def text_vec(out_u16: np.ndarray) -> np.ndarray:
    return l2(dequant(out_u16, TXT_OUT_QP).reshape(-1, 768))


def embedding_q_from_i8(ids: np.ndarray, i8: np.ndarray, i8_scale: np.ndarray, u16_scale: float, u16_zp: int) -> np.ndarray:
    """토큰 id 64개 → int8 표 행 → 실수 → 텐서 단위 uint16 재양자화 → [1,64,768] (ARCHITECTURE 2.2)."""
    ids = ids.reshape(-1)
    real = i8[ids].astype(np.float32) * i8_scale.reshape(-1)[ids][:, None]
    return np.clip(np.rint(real / np.float32(u16_scale)) + u16_zp, 0, 65535).astype(np.uint16)[None]
