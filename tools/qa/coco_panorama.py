"""S2-60 넓은 파노라마: COCO 로 합성한 3:1 이상 파노라마에서 임베딩 방식 비교(PC, 원본 AI Hub ONNX, ORT CPU).

파노라마 두 종류(개인 사진 없음, COCO val2017 만):
  strip  한 장에서 잘라 낸 3:1·4:1 띠(이어진 한 장면). 사물 = 상자의 70% 이상이 띠 안 + 띠 넓이의 2% 이상.
  concat 서로 다른 3~4장을 같은 높이로 이어 붙임(4:1 안팎). 사물 = 그 칸 넓이의 2% 이상인 인스턴스.
임베딩 방식(기기 embedFrom 과 같은 절차: 짧은 변이 448 미만이 될 때까지 1/2 축소 → 224):
  squash  지금 방식(224×224 로 찌그러뜨림)
  tiles   짧은 변 크기 정사각 조각 ceil(긴 변/짧은 변)개를 고르게(겹침 포함) → 조각마다 벡터
  pad     비율 유지 축소 + 위아래를 평균색으로 채운 224×224 한 장
검색 점수 = 그 사진 벡터들 중 최댓값(동영상 장면과 같은 규칙). 첫 화면 규칙 = RankingConfig(top10 + p≥0.005, 0.05 접기).
질의: coco-val2017-queries.json 의 QA-object(한국어, "a photo of {q}" — prompts.npz).
  파노라마 Hit@10: 갤러리 = 일반 5천 장 중 그 사물이 없는 사진 + 파노라마 전부, 정답 = 그 사물이 든 파노라마(3장 이상인 질의만).
  일반 사진 Hit@10: 207 질의 전부, 갤러리 = 일반 5천 장 + 그 질의의 정답 사진으로 만들지 않은 파노라마(진짜 방해물),
  정답 = 원래 정답(일반 사진)만 — 파노라마 벡터가 끼어드는지.

사용: uv run --frozen --project tools/model-bundle python -I tools/qa/coco_panorama.py <repo>
입력: models/qa/coco-val2017/{val2017,annotations}, models/qa/offline/{vec-npu.bin,prompts.npz}
출력: models/qa/offline/panorama-vecs.npz, 표준 출력에 표
"""
import json
import math
import struct
import sys
from collections import defaultdict
from pathlib import Path

import numpy as np
from PIL import Image

REPO = Path(sys.argv[1])
sys.path.insert(0, str(REPO / "tools/model-bundle"))
from build_bundle import cpu, find, unzip_siglip, verify_sources  # noqa: E402
from potoq_bundle import prep  # noqa: E402

SIDE = 224
SCALE, BIAS = 112.669, -16.7717
COCO = REPO / "models/qa/coco-val2017"
OFF = REPO / "models/qa/offline"


def halve_then(im: Image.Image, size) -> Image.Image:
    """AndroidMediaDecoder.embedFrom 과 같은 축소: 짧은 변/2 ≥ 224 인 동안 1/2(필터) → 마지막에 size 로."""
    while min(im.size) // 2 >= SIDE:
        im = im.resize((max(1, im.width // 2), max(1, im.height // 2)), Image.BILINEAR)
    return im.resize(size, Image.BILINEAR)


def squash(im):
    return [halve_then(im, (SIDE, SIDE))]


def tiles(im):
    w, h = im.size
    s, long = min(w, h), max(w, h)
    n = math.ceil(long / s)
    out = []
    for k in range(n):
        off = 0 if n == 1 else round(k * (long - s) / (n - 1))
        box = (off, 0, off + s, s) if w >= h else (0, off, s, off + s)
        out.append(halve_then(im.crop(box), (SIDE, SIDE)))
    return out


def pad(im):
    w, h = im.size
    k = SIDE / max(w, h)
    small = halve_then(im, (max(1, round(w * k)), max(1, round(h * k))))
    mean = tuple(int(c) for c in np.asarray(small).reshape(-1, 3).mean(0))
    canvas = Image.new("RGB", (SIDE, SIDE), mean)
    canvas.paste(small, ((SIDE - small.width) // 2, (SIDE - small.height) // 2))
    return [canvas]


def main() -> None:
    inst = json.load(open(COCO / "annotations/instances_val2017.json", encoding="utf-8"))
    cats = {c["id"]: c["name"] for c in inst["categories"]}
    imgs = {i["id"]: i for i in inst["images"]}
    anns = defaultdict(list)
    for a in inst["annotations"]:
        if not a.get("iscrowd"):
            anns[a["image_id"]].append((cats[a["category_id"]], a["bbox"]))
    ids = sorted(imgs)

    # 파노라마 만들기(결정적: id 해시로 고른다)
    panos = []  # (name, PIL, set(cat))
    src = {}  # name → 원본 COCO id 들
    land = [i for i in ids if imgs[i]["width"] >= imgs[i]["height"] * 1.2]
    pick = sorted(land, key=lambda i: (i * 2654435761) % 1_000_003)
    for n, iid in enumerate(pick[:400]):
        r = 3 if n % 2 == 0 else 4
        W, H = imgs[iid]["width"], imgs[iid]["height"]
        sh = W // r
        boxes = anns[iid]
        cy = (max(boxes, key=lambda b: b[1][2] * b[1][3])[1][1] + max(boxes, key=lambda b: b[1][2] * b[1][3])[1][3] / 2) if boxes else H / 2
        y0 = int(min(max(cy - sh / 2, 0), H - sh))
        lab = set()
        for name, (x, y, bw, bh) in boxes:
            inter = max(0, min(y + bh, y0 + sh) - max(y, y0)) * bw
            if bw * bh > 0 and inter >= 0.7 * bw * bh and inter >= 0.02 * W * sh:
                lab.add(name)
        im = Image.open(COCO / "val2017" / f"{iid:012d}.jpg").convert("RGB").crop((0, y0, W, y0 + sh))
        panos.append((f"strip{r}-{iid}", im, lab)); src[f"strip{r}-{iid}"] = {iid}
    rest = pick[400:]
    for n in range(200):
        k = 3 if n % 2 == 0 else 4
        group, rest = rest[:k], rest[k:]
        parts, lab = [], set()
        for iid in group:
            im = Image.open(COCO / "val2017" / f"{iid:012d}.jpg").convert("RGB")
            hh = 360
            im = im.resize((round(im.width * hh / im.height), hh), Image.BILINEAR)
            parts.append(im)
            W, H = imgs[iid]["width"], imgs[iid]["height"]
            lab |= {name for name, (x, y, bw, bh) in anns[iid] if bw * bh >= 0.02 * W * H}
        canvas = Image.new("RGB", (sum(p.width for p in parts), 360))
        x = 0
        for p in parts:
            canvas.paste(p, (x, 0)); x += p.width
        panos.append((f"concat{k}-{n}", canvas, lab)); src[f"concat{k}-{n}"] = set(group)
    print("panoramas", len(panos), "aspect min %.2f" % min(p[1].width / p[1].height for p in panos), flush=True)

    # 임베딩
    cache = OFF / "panorama-vecs.npz"
    modes = {"squash": squash, "tiles": tiles, "pad": pad}
    if cache.is_file():
        z = np.load(cache, allow_pickle=True); vec = z["vec"].item()
    else:
        srcs = verify_sources()
        sess = cpu(find(unzip_siglip(srcs["siglip2_zip"], REPO / "models" / "work"), "image_encoder.onnx"))
        name_in = sess.get_inputs()[0].name
        vec = {}
        for j, (name, im, _) in enumerate(panos):
            for m, f in modes.items():
                vec[(name, m)] = np.stack([prep.image_vec(sess.run(None, {name_in: prep.image_u16(t)})[0])[0] for t in f(im)])
            if j % 100 == 0:
                print("embedded", j, flush=True)
        np.savez(cache, vec=np.array(vec, dtype=object))

    # 갤러리(일반 = 기기 NPU 벡터)
    raw = (OFF / "vec-npu.bin").read_bytes()
    cnt = struct.unpack(">i", raw[:4])[0]
    rec = np.frombuffer(raw[4:], dtype=np.dtype([("id", ">i8"), ("v", ">f4", 768)]), count=cnt)
    nid = rec["id"].astype(np.int64); NV = rec["v"].astype(np.float32)
    P = np.load(OFF / "prompts.npz"); PV = dict(zip(P["keys"].tolist(), P["vecs"]))
    qs = json.load(open(REPO / "tools/qa/coco-val2017-queries.json", encoding="utf-8"))["queries"]
    obj_en = {}
    for q in qs:
        if q["kind"] == "QA-object":
            obj_en[q["id"]] = q["id"].removeprefix("obj-").replace("_", " ")

    def tvec(q, lang):
        k = f"{q['id']}|{lang}|{'a photo of {q}' if lang == 'ko' else '{q}'}"
        return PV.get(k)

    def first_screen(scores):
        """scores: 사진별 최댓값 코사인 → 첫 화면 순서(점수순, S2-02 평평한 격자)."""
        minc = (math.log(0.005 / 0.995) - BIAS) / SCALE
        idx = np.where(scores >= minc)[0]
        idx = idx[np.argsort(-scores[idx], kind="stable")][:500]
        p = 1 / (1 + np.exp(-(SCALE * scores[idx] + BIAS)))
        shown = p >= 0.05
        shown[:10] |= p[:10] >= 0.005
        return idx[shown]

    def pano_scores(t, mode):
        """mode: squash | pad | tiles | squash+tiles[-δ] (조각 점수에서 δ 를 빼고 찌그러뜨린 벡터와 최댓값)."""
        if mode == "squash+tmean":
            out = []
            for name, _, _ in panos:
                m = vec[(name, "tiles")].mean(0)
                m = m / np.linalg.norm(m)
                out.append(max(float((vec[(name, "squash")] @ t).max()), float(m @ t)))
            return np.array(out, np.float32)
        if mode.startswith("squash+tiles*"):
            f = float(mode.split("*")[1])
            return np.array([max(float((vec[(name, "squash")] @ t).max()), float((vec[(name, "tiles")] @ t).max()) * f)
                             for name, _, _ in panos], np.float32)
        if mode.startswith("squash+tiles"):
            d = float(mode.split("-")[1]) if "-" in mode else 0.0
            return np.array([max(float((vec[(name, "squash")] @ t).max()), float((vec[(name, "tiles")] @ t).max()) - d)
                             for name, _, _ in panos], np.float32)
        return np.array([float((vec[(name, mode)] @ t).max()) for name, _, _ in panos], np.float32)

    import os
    variants = ["squash", "pad", "tiles", "squash+tiles", "squash+tiles-0.005", "squash+tiles-0.01", "squash+tiles-0.015", "squash+tiles-0.02",
                os.environ.get("POTOQ_PANO_EXTRA", "squash+tmean,squash+tiles*0.95,squash+tiles*0.92,squash+tiles*0.9").split(",")]
    variants = variants[:-1] + variants[-1]
    share = int(os.environ.get("POTOQ_PANO_EVERY", "1"))  # 일반 사진 측정에서 파노라마를 n 개마다 하나만(실제 비율 흉내)
    print("\n== panorama queries (QA-object ko, 'a photo of {q}') ==")
    for mode in variants:
        n = h10 = w3 = 0
        for q in qs:
            if q["kind"] != "QA-object":
                continue
            cat = obj_en[q["id"]]
            relp = [j for j, (_, _, lab) in enumerate(panos) if cat in lab]
            t = tvec(q, "ko")
            if len(relp) < 3 or t is None:
                continue
            normal_rel = set(q["relevant"])
            keep = np.array([i not in normal_rel for i in nid.tolist()])
            s_norm = np.where(keep, NV @ t, -9).astype(np.float32)
            s = np.concatenate([s_norm, pano_scores(t, mode)])
            top = first_screen(s)[:10]
            rel = {len(nid) + j for j in relp}
            n += 1; h10 += any(i in rel for i in top); w3 += not any(i in rel for i in top[:3])
        print(f"{mode:13s} n={n} Hit@10 {h10 / n:.3f} wrongTop3 {w3 / n:.3f}", flush=True)

    print(f"\n== normal photos (207 queries ko+en, every {share}th panorama as distractor) ==")
    for mode in ["none"] + variants:
        agg = defaultdict(lambda: [0, 0])
        for q in qs:
            for lang in ("ko", "en"):
                t = tvec(q, lang)
                rs = set(q["relevant"])
                rel = {k for k, i in enumerate(nid.tolist()) if i in rs}
                if t is None or len(rel) < 3:
                    continue
                s = NV @ t
                if mode != "none":
                    ps = pano_scores(t, mode)
                    ps[[j for j, (name, _, _) in enumerate(panos) if src[name] & rs or j % share]] = -9
                    s = np.concatenate([s, ps])
                top = first_screen(s.astype(np.float32))[:10]
                a = agg[lang]; a[0] += 1; a[1] += any(i in rel for i in top)
        print(f"{mode:13s} " + "  ".join(f"{l}: Hit@10 {a[1] / a[0]:.3f} (n={a[0]})" for l, a in agg.items()), flush=True)


if __name__ == "__main__":
    main()
