"""COCO 질의 ko/en 텍스트 벡터(원본 AI Hub ONNX, ORT CPU) → models/qa/offline/text.npz
사용: uv run --frozen --project tools/model-bundle python -I tools/qa/coco_textvecs.py <repo>  (models/qa/offline/ 아래, git 밖)
"""
import json, sys
from pathlib import Path
import numpy as np
REPO = Path(sys.argv[1])
sys.path.insert(0, str(REPO / "tools/model-bundle"))
from build_bundle import cpu, find, unzip_siglip, verify_sources
from potoq_bundle import prep
from transformers import AutoTokenizer
srcs = verify_sources()
unz = unzip_siglip(srcs["siglip2_zip"], REPO / "models" / "work")
s = cpu(find(unz, "text_encoder.onnx"))
tok = AutoTokenizer.from_pretrained(str(srcs["tokenizer"]))
qs = json.load(open(REPO / "tools/qa/coco-val2017-queries.json", encoding="utf-8"))["queries"]
keys, vecs = [], []
for q in qs:
    for lang in ("ko", "en"):
        t = q.get(lang)
        if not t: continue
        ids = np.array(tok(t.strip().lower(), padding="max_length", max_length=64, truncation=True)["input_ids"], np.int32)
        vecs.append(prep.text_vec(s.run(None, {"input_ids": ids[None]})[0])[0]); keys.append(f"{q['id']}|{lang}")
np.savez(REPO / "models/qa/offline/text.npz", keys=np.array(keys), vecs=np.asarray(vecs, np.float32))
print(len(keys))
