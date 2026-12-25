"""S2-04 템플릿 조합 비교(첫 화면 규칙 = 현재 RankingConfig: top10 + p≥0.005, 그 밖은 0.05 접기).
사용: uv run --frozen --project tools/model-bundle python -I tools/qa/coco_prompt_eval.py <repo> [N=5000] ['ko=["{q}","{q} 사진"]' 'en=["{q}"]' ...]
인자가 없으면 미리 정한 후보를 모두 돈다. 입력: models/qa/offline/prompts.npz (coco_prompt_vecs.py)
"""
import json, sys
from pathlib import Path
import numpy as np
sys.path.insert(0, str(Path(__file__).resolve().parent))
import coco_cutoff_eval as ev  # noqa: E402

import os
HELDOUT = os.environ.get("POTOQ_QA_SET") == "heldout"  # 따로 뗀 85개 질의(make_coco_heldout.py)
if HELDOUT:
    ev.qs = json.load(open(ev.REPO / "tools/qa/coco-val2017-heldout.json", encoding="utf-8"))["queries"]
P = np.load(ev.REPO / "models/qa/offline" / ("prompts-heldout.npz" if HELDOUT else "prompts.npz")); PV = dict(zip(P["keys"].tolist(), P["vecs"]))
qids = sorted({k.split("|")[0] + "|" + k.split("|")[1] for k in PV})

def vectors(ko, en):
    out = {}
    for key in qids:
        temps = ko if key.endswith("|ko") else en
        vs = [PV[f"{key}|{t}"] for t in temps if f"{key}|{t}" in PV]
        if not vs: continue
        m = np.mean(vs, axis=0); out[key] = (m / np.linalg.norm(m)).astype(np.float32)
    return out

def score(ko, en):
    ev.T = vectors(ko, en)
    return ev.run({"topk": 10})

CANDS = []
KO = ["{q}", "{q} 사진", "{q}의 사진", "{q}이 있는 사진", "{q} 사진입니다", "사진: {q}", "a photo of {q}", "{q} 이미지", "{q}, 사진", "{q} 풍경"]
EN = ["{q}"]
for t in KO: CANDS.append(([t], EN))
for t in KO[1:]: CANDS.append((["{q}", t], EN))
CANDS += [(["{q}", "{q} 사진", "{q}의 사진"], EN), (["{q} 사진", "{q}의 사진", "{q} 이미지"], EN), (["{q}", "{q} 사진", "a photo of {q}"], EN)]
for e in (["a photo of {q}"], ["a photo of {q}."], ["{q}", "a photo of {q}"], ["this is a photo of {q}"]): CANDS.append((["{q}"], e))
BYKIND = os.environ.get("POTOQ_QA_BYKIND") == "1"  # 질의 종류(kind)별로 나눠서
if len(sys.argv) > 3:
    args = dict(a.split("=", 1) for a in sys.argv[3:]); CANDS = [(json.loads(args.get("ko", '["{q}"]')), json.loads(args.get("en", '["{q}"]')))]
if BYKIND:
    allq = ev.qs
    for kind in sorted({q["kind"] for q in allq}):
        ev.qs = [q for q in allq if q["kind"] == kind]
        row = [f"{kind:8s} n={len(ev.qs):3d}"]
        for ko, en in CANDS:
            r = score(ko, en)["ko"]
            row.append(f"{json.dumps(ko, ensure_ascii=False)}: hit10 {r['hit10']:.3f} w3 {r['wrong3']:.3f}")
        print(" | ".join(row), flush=True)
    sys.exit(0)
for ko, en in CANDS:
    r = score(ko, en)
    print(f"ko={json.dumps(ko, ensure_ascii=False):44s} en={json.dumps(en):34s} | ko hit10 {r['ko']['hit10']:.3f} w3 {r['ko']['wrong3']:.3f} p10 {r['ko']['p10']:.3f} flood {r['ko']['flood']:.1f} | "
          f"ko-twin {r['ko-twin']['hit10']:.3f} | en hit10 {r['en']['hit10']:.3f} w3 {r['en']['wrong3']:.3f} flood {r['en']['flood']:.1f}", flush=True)
