"""인코더 기기 검증 세트(코어 A M3): 합성 그림 50장 + 질의 50개와 PC 기준 벡터(원본 AI Hub ONNX, ORT CPU).
앱 androidTest(EncoderVerifyTest)가 같은 입력을 기기 인코더로 돌려 코사인 ≥ 0.99(NPU)/0.999(CPU)를 확인한다.
개인 사진은 쓰지 않는다(합성 그림만).

사용: uv run --frozen --project tools/model-bundle python -I tools/model-bundle/gen_verify.py
출력: models/verify-v1/{images/NN.png, queries.txt, image_ref.f32, text_ref.f32}
"""
from __future__ import annotations

import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
from build_bundle import cpu, find, unzip_siglip, verify_sources  # noqa: E402
from potoq_bundle import prep, synth  # noqa: E402
from potoq_bundle.common import REPO  # noqa: E402
from transformers import AutoTokenizer  # noqa: E402

QUERIES = [
    "빨간 원", "파란 줄무늬", "영수증", "합계 48,000원", "회의 자료", "동심원 무늬", "노이즈 질감", "초록색 그라디언트",
    "a red circle", "blue stripes", "a receipt", "colorful noise texture", "concentric circles", "a white card with text",
    "카페 라떼", "SALE 50%", "주문 완료", "서울우유", "Thank you", "택배 도착", "감가상각", "2026.12.25", "SKU-AB12",
    "노란 사각형", "보라색 배경", "흰 종이에 쓴 글자", "a yellow square", "purple background", "orange gradient",
    "검은 선", "diagonal lines", "a target pattern", "a document", "a screenshot", "a photo of a dog", "바다", "강아지",
    "생일 케이크", "벚꽃", "말차 파르페", "matcha parfait", "rain umbrella", "ラーメン", "東京タワー", "고양이 짤",
    "카톡 대화 캡처", "예방접종 수첩", "근무표", "세금계산서", "this is a photo of a red circle.",
]
assert len(QUERIES) == 50


def main() -> None:
    srcs = verify_sources()
    unz = unzip_siglip(srcs["siglip2_zip"], REPO / "models" / "work")
    img_s = cpu(find(unz, "image_encoder.onnx"))
    txt_s = cpu(find(unz, "text_encoder.onnx"))
    tok = AutoTokenizer.from_pretrained(str(srcs["tokenizer"]))
    out = REPO / "models" / "verify-v1"
    (out / "images").mkdir(parents=True, exist_ok=True)

    img_name = img_s.get_inputs()[0].name
    img_vecs = []
    for i in range(50):
        im = synth.scene(i)
        im.save(out / "images" / f"{i:02d}.png")
        o = img_s.run(None, {img_name: prep.image_u16(im)})[0]
        img_vecs.append(prep.image_vec(o)[0])
    txt_vecs = []
    for q in QUERIES:
        ids = np.array(tok(q.lower(), padding="max_length", max_length=64, truncation=True)["input_ids"], np.int32)
        o = txt_s.run(None, {"input_ids": ids[None]})[0]
        txt_vecs.append(prep.text_vec(o)[0])
    np.asarray(img_vecs, "<f4").tofile(out / "image_ref.f32")
    np.asarray(txt_vecs, "<f4").tofile(out / "text_ref.f32")
    (out / "queries.txt").write_text("\n".join(QUERIES) + "\n", encoding="utf-8", newline="\n")
    sims = np.asarray(txt_vecs) @ np.asarray(img_vecs).T
    print("written", out, "top1 per query:", sims.argmax(1).tolist())


if __name__ == "__main__":
    main()
