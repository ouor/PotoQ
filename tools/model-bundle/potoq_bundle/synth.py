"""결정적 합성 이미지(개인 사진 없음). 자가 시험·기기 검증 세트에 쓴다.

같은 seed 면 같은 픽셀이 나온다(PIL 그리기 + numpy 난수). 글자 그림은 Windows 맑은 고딕을 쓰고,
없으면 PIL 기본 글꼴로 대신한다(그 경우 해시가 달라지므로 selftest.json 에 글꼴을 기록한다).
"""
from __future__ import annotations

from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

FONT_CANDIDATES = [Path("C:/Windows/Fonts/malgun.ttf"), Path("/usr/share/fonts/truetype/nanum/NanumGothic.ttf")]


def font(size: int):
    for p in FONT_CANDIDATES:
        if p.exists():
            return ImageFont.truetype(str(p), size), p.name
    return ImageFont.load_default(), "default"


PALETTE = [(220, 40, 40), (40, 160, 60), (40, 80, 220), (240, 200, 40), (250, 250, 250), (20, 20, 20),
           (240, 130, 30), (150, 60, 200), (90, 200, 220), (140, 100, 60)]
WORDS = ["영수증", "합계 48,000원", "카페 라떼", "회의 자료", "SALE 50%", "주문 완료", "서울우유", "Thank you",
         "택배 도착", "감가상각", "2026.12.25", "SKU-AB12"]


def scene(i: int, size: int = 224) -> Image.Image:
    """i 번째 합성 장면. 종류: 0 그라디언트+도형, 1 줄무늬, 2 글자 카드, 3 노이즈 질감, 4 동심원."""
    rng = np.random.default_rng(1000 + i)
    kind = i % 5
    c1, c2 = PALETTE[i % len(PALETTE)], PALETTE[(i * 3 + 1) % len(PALETTE)]
    if kind == 3:
        base = rng.integers(0, 256, (size // 8, size // 8, 3), dtype=np.uint8)
        im = Image.fromarray(base).resize((size, size), Image.BICUBIC)
    else:
        t = np.linspace(0, 1, size, dtype=np.float32)[None, :, None]
        grad = (np.array(c1, np.float32) * (1 - t) + np.array(c2, np.float32) * t)
        im = Image.fromarray(np.repeat(grad, size, axis=0).astype(np.uint8))
    d = ImageDraw.Draw(im)
    if kind == 0:
        for _ in range(3):
            x0, y0 = rng.integers(0, size - 60, 2)
            w, h = rng.integers(30, 120, 2)
            col = PALETTE[int(rng.integers(0, len(PALETTE)))]
            if rng.random() < 0.5:
                d.ellipse([x0, y0, x0 + w, y0 + h], fill=col)
            else:
                d.rectangle([x0, y0, x0 + w, y0 + h], fill=col)
    elif kind == 1:
        step = int(rng.integers(8, 28))
        for x in range(0, size * 2, step * 2):
            d.line([(x, 0), (x - size, size)], fill=c2, width=step // 2)
    elif kind == 2:
        d.rectangle([12, 20, size - 12, size - 20], fill=(250, 250, 245))
        f, _ = font(max(12, size // 9))
        for k in range(3):
            d.text((22, 34 + k * (size // 5)), WORDS[(i + k) % len(WORDS)], fill=(20, 20, 20), font=f)
    elif kind == 4:
        cx, cy = rng.integers(size // 4, 3 * size // 4, 2)
        for r in range(size, 0, -int(rng.integers(10, 24))):
            col = c1 if (r // 10) % 2 else c2
            d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=col)
    return im.convert("RGB")


def receipt(width: int = 900, height: int = 900) -> Image.Image:
    """OCR 자가 시험용 가상 영수증(가상 상호)."""
    im = Image.new("RGB", (width, height), (246, 244, 238))
    d = ImageDraw.Draw(im)
    f, _ = font(40)
    lines = ["포톡상회 거래명세서", "사업자번호 000-00-00000", "서울우유 1L  2,500원", "말차 파르페  9,000원",
             "합계 48,000원", "SKU-AB12/34 Thank you"]
    for k, s in enumerate(lines):
        d.text((60, 70 + k * 120), s, fill=(25, 25, 25), font=f)
    return im


def text_line(text: str, height: int = 48, width: int = 320) -> Image.Image:
    """rec 자가 시험용 한 줄(높이 48, 폭 width 에 왼쪽 정렬, 나머지 흰 배경)."""
    f, _ = font(34)
    im = Image.new("RGB", (width, height), (255, 255, 255))
    ImageDraw.Draw(im).text((6, 4), text, fill=(10, 10, 10), font=f)
    return im
