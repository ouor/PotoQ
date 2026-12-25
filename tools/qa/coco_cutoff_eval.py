"""오프라인 첫 화면 기준 비교. 기기 벡터(vec-npu.bin) + PC 텍스트 벡터. SearchRanker 접기·날짜 묶음 재현.
사용: uv run --frozen --project tools/model-bundle python -I tools/qa/coco_cutoff_eval.py <repo> <N> name='{"topk":10}' ...  (vec-npu.bin 은 CocoHit10Test 가 기기에 남긴 것을 pull)
"""
import json, struct, sys, re
from pathlib import Path
import numpy as np
REPO = Path(sys.argv[1]); N = int(sys.argv[2]) if len(sys.argv) > 2 else 5000
SCALE, BIAS = 112.669, -16.7717
raw = (REPO / "models/qa/offline/vec-npu.bin").read_bytes()
n = struct.unpack(">i", raw[:4])[0]
rec = np.frombuffer(raw[4:], dtype=np.dtype([("id", ">i8"), ("v", ">f4", 768)]), count=n)
order = np.argsort(rec["id"]); ids_all = rec["id"][order].astype(np.int64); V_all = rec["v"][order].astype(np.float32)
ids = ids_all[:N]; V = V_all[:N]
day = np.array([(i * 2654435761) % 730 for i in ids.tolist()]); sk = np.array([(i * 40503) % 86_000_000 for i in ids.tolist()]) + day * 86_400_000
t = np.load(REPO / "models/qa/offline/text.npz"); T = dict(zip(t["keys"].tolist(), t["vecs"]))
qs = json.load(open(REPO / "tools/qa/coco-val2017-queries.json", encoding="utf-8"))["queries"]
idpos = {int(x): k for k, x in enumerate(ids.tolist())}
def prob(cos, bias=BIAS): return 1 / (1 + np.exp(-(SCALE * cos + bias)))
MINCOS = (np.log(0.005 / 0.995) - BIAS) / SCALE
HANGUL = re.compile("[\uac00-\ud7a3\u3131-\u318e]")

def screen(cos, keep_mask, policy, lang_ko):
    """cos: 갤러리 전체 코사인, keep_mask: 갤러리에 있는 사진. 반환 첫 화면 순서(인덱스)."""
    c = np.where(keep_mask, cos, -9)
    cand = np.where(c >= MINCOS)[0]
    cand = cand[np.argsort(-c[cand])][:500]
    if len(cand) == 0: return []
    p = prob(c[cand], BIAS + (policy.get("ko_bias", 0) if lang_ko else 0))
    shown = p >= policy.get("fold", 0.05)
    if "topk" in policy:  # 최상위 K 장은 p_floor 이상이면 보인다
        k = policy["topk"]; shown[:k] |= p[:k] >= policy.get("floor", 0.005)
    if "rel" in policy:   # 최고 코사인 대비 δ 안쪽도 보인다(바닥 이상)
        shown |= (c[cand] >= c[cand[0]] - policy["rel"]) & (p >= policy.get("floor", 0.005))
    main = cand[shown]; sc = p[shown]
    groups = {}
    for i, s in zip(main.tolist(), sc.tolist()): groups.setdefault(day[i], []).append((s, sk[i], i))
    gl = sorted(groups.items(), key=lambda kv: (-max(x[0] for x in kv[1]), -kv[0]))
    return [i for _, hs in gl for _, _, i in sorted(hs, key=lambda x: (-x[0], -x[1]))]

def run(policy):
    agg = {}
    for q in qs:
        rel = {idpos[r] for r in q["relevant"] if r in idpos}
        if len(rel) < 3: continue
        for lang in ("ko", "en"):
            key = f"{q['id']}|{lang}"
            if key not in T: continue
            cos = V @ T[key]
            full = np.ones(len(ids), bool)
            top = screen(cos, full, policy, lang == "ko")[:10]
            out = full.copy(); out[list(rel)] = False
            flood = len(screen(cos, out, policy, lang == "ko"))
            b = "en" if lang == "en" else ("ko-twin" if q.get("en") else "ko-only")
            a = agg.setdefault(b, np.zeros(6))
            a += [1, any(i in rel for i in top), sum(i in rel for i in top) / 10, not any(i in rel for i in top[:3]), len(top), min(flood, 50)]
    res = {}
    for b in ("ko-twin", "ko-only", "en"):
        a = agg[b]; res[b] = dict(n=int(a[0]), hit10=a[1] / a[0], p10=a[2] / a[0], wrong3=a[3] / a[0], screen=a[4] / a[0], flood=a[5] / a[0])
    k = agg["ko-twin"] + agg["ko-only"]; res["ko"] = dict(n=int(k[0]), hit10=k[1] / k[0], p10=k[2] / k[0], wrong3=k[3] / k[0], screen=k[4] / k[0], flood=k[5] / k[0])
    return res

if __name__ == "__main__":
  POLICIES = {k: json.loads(v) for k, v in (a.split("=", 1) for a in sys.argv[3:])} or {"base": {}}
  for name, pol in POLICIES.items():
    r = run(pol)
    print(f"{name:14s} " + "  ".join(f"{b}: hit10 {r[b]['hit10']:.3f} p10 {r[b]['p10']:.3f} w3 {r[b]['wrong3']:.3f} scr {r[b]['screen']:.1f} flood {r[b]['flood']:.1f}" for b in ("ko", "en")))
