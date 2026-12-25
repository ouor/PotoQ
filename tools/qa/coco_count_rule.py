"""S2-01 장수 규칙 PC 확인용 입력: COCO 질의 20개(한국어 10 + 영어 10)의 의미 후보(id·코사인)와 이 스크립트가 센 첫 화면/접힘 장수.
:core:index CocoCountRuleTest 가 같은 후보를 실제 SearchRanker 에 넣어 장수가 같은지, 중복·라이브러리 초과가 없는지 본다.
사용: uv run --frozen --project tools/model-bundle python -I tools/qa/coco_count_rule.py <repo> [N=5000]
출력: models/qa/offline/count-rule-<N>.json (git 밖)
"""
import json, sys
from pathlib import Path
import numpy as np
sys.path.insert(0, str(Path(__file__).resolve().parent))
import coco_cutoff_eval as ev  # noqa: E402  (sys.argv[1:3] 을 그대로 읽는다)

f32 = np.float32
SCALE, BIAS = f32(ev.SCALE), f32(ev.BIAS)
FOLD, FLOOR, TOP = f32(0.05), f32(0.005), 10  # RankingConfig 기본값과 같게
MINCOS = f32((np.log(f32(0.005) / (f32(1) - f32(0.005))) - BIAS) / SCALE)  # cosineAt(MIN_PROBABILITY)

def prob(cos):  # Kotlin RankingConfig.probability: float 로 z, double 로 시그모이드
    z = (SCALE * cos + BIAS).astype(np.float32)
    return (1.0 / (1.0 + np.exp(-z.astype(np.float64)))).astype(np.float32)

picked = {"ko": [], "en": []}
for q in ev.qs:
    rel = {ev.idpos[r] for r in q["relevant"] if r in ev.idpos}
    if len(rel) < 3: continue
    for lang in ("ko", "en"):
        key = f"{q['id']}|{lang}"
        if key in ev.T and len(picked[lang]) < 10: picked[lang].append(key)
out = []
for key in picked["ko"] + picked["en"]:
    cos = (ev.V @ ev.T[key].astype(np.float32)).astype(np.float32)
    cand = np.where(cos >= MINCOS)[0]
    cand = cand[np.argsort(-cos[cand], kind="stable")][:500]
    p = prob(cos[cand])
    shown = p >= FOLD
    order = np.argsort(-p, kind="stable")
    extra = [i for i in order if not shown[i] and p[i] >= FLOOR][: max(0, TOP - int(shown.sum()))]
    shown[extra] = True
    out.append(dict(key=key, ids=ev.ids[cand].tolist(), cos=[float(c) for c in cos[cand]],
                    day=[int(ev.day[i]) for i in cand], sortKey=[int(ev.sk[i]) for i in cand],
                    shown=int(shown.sum()), folded=int(len(cand) - shown.sum())))
dst = ev.REPO / f"models/qa/offline/count-rule-{len(ev.ids)}.json"
dst.write_text(json.dumps(dict(library=len(ev.ids), queries=out)), encoding="utf-8")
print(dst, [(o["key"], o["shown"], o["folded"]) for o in out])
