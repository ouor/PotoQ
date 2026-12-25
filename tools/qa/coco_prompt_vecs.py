"""S2-04 프롬프트 템플릿 후보: COCO 질의마다 템플릿별 텍스트 벡터(원본 AI Hub ONNX, ORT CPU, 기기와 같은 소문자화).
사용: uv run --frozen --project tools/model-bundle python -I tools/qa/coco_prompt_vecs.py <repo> [질의 json] [출력 이름]
출력: models/qa/offline/prompts.npz (keys = "<질의id>|<lang>|<템플릿>", git 밖). 따로 뗀 세트: coco-val2017-heldout.json prompts-heldout.npz
"""
import json, sys
from pathlib import Path
import numpy as np
REPO = Path(sys.argv[1])
sys.path.insert(0, str(REPO / "tools/model-bundle"))
from build_bundle import cpu, find, unzip_siglip, verify_sources  # noqa: E402
from potoq_bundle import prep  # noqa: E402
from transformers import AutoTokenizer  # noqa: E402

KO = ["{q}", "{q} 사진", "{q}의 사진", "{q}이 있는 사진", "{q} 사진입니다", "사진: {q}", "a photo of {q}", "{q} 이미지", "{q}, 사진", "{q} 풍경"]
EN = ["{q}", "a photo of {q}", "a photo of {q}.", "this is a photo of {q}", "{q} photo"]
srcs = verify_sources()
s = cpu(find(unzip_siglip(srcs["siglip2_zip"], REPO / "models" / "work"), "text_encoder.onnx"))
tok = AutoTokenizer.from_pretrained(str(srcs["tokenizer"]))
QFILE = sys.argv[2] if len(sys.argv) > 2 else "tools/qa/coco-val2017-queries.json"
OUT = sys.argv[3] if len(sys.argv) > 3 else "prompts.npz"
qs = json.load(open(REPO / QFILE, encoding="utf-8"))["queries"]
keys, vecs = [], []
for q in qs:
    for lang, temps in (("ko", KO), ("en", EN)):
        t = q.get(lang)
        if not t: continue
        for tp in temps:
            text = tp.replace("{q}", t.strip()).lower()
            ids = np.array(tok(text, padding="max_length", max_length=64, truncation=True)["input_ids"], np.int32)
            vecs.append(prep.text_vec(s.run(None, {"input_ids": ids[None]})[0])[0]); keys.append(f"{q['id']}|{lang}|{tp}")
np.savez(REPO / "models/qa/offline" / OUT, keys=np.array(keys), vecs=np.asarray(vecs, np.float32))
print(len(keys))
