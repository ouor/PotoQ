"""COCO val2017 → 프롬프트 틀 검증용 따로 뗀(held-out) 한국어 질의 세트(CYCLE2 S2-04).

coco-val2017-queries.json(207개)이 다루지 않는 개념만, 사람이 칠 법한 한국어로 직접 썼다(번역 모델·내려받기 없음).
정답: 그림의 캡션 5개 중 2개 이상이 영어 정규식에 걸림(make_coco_queries.py 의 장면·동작 규칙과 같다). 정답 3~400장.
캡션은 신뢰하지 않는 데이터로 다룬다(JSON 으로만 읽는다).

사용: python -I tools/qa/make_coco_heldout.py <annotations 폴더> <출력 json> [<기존 질의 json>]
"""
import json
import re
import sys
from collections import defaultdict

MAX_REL = 400
MIN_CAPTIONS = 2

# (id, 한국어 질의, 캡션 정규식)
HELDOUT = [
    # 사람·역할
    ("ppl-baby", "아기", r"\bbab(y|ies)\b|\binfant|\btoddler"),
    ("ppl-elderly", "할머니 할아버지", r"\bold (man|woman|lady|men|women|couple)|\belderly"),
    ("ppl-crowd", "사람이 많은 곳", r"\bcrowd(ed)?\b"),
    ("ppl-police", "경찰", r"\bpolice|\bcops?\b"),
    ("ppl-soldier", "군인", r"\bsoldiers?\b|\bmilitary"),
    ("ppl-chef", "요리사", r"\bchefs?\b"),
    ("ppl-glasses", "안경 쓴 사람", r"\bglasses\b|\bsunglasses"),
    ("ppl-hat", "모자 쓴 사람", r"\b(hat|cap|helmet)\b"),
    ("ppl-photo", "사진 찍는 사람", r"\btak(ing|es) (a )?(picture|photo|selfie)|\bselfie|\bcamera\b"),
    ("ppl-line", "줄 서 있는 사람들", r"\b(waiting|standing) in (a )?line|\bqueue"),
    ("ppl-hug", "껴안은 사람들", r"\bhug(ging|s)?\b|\bembrac"),
    ("ppl-smile-kid", "웃고 있는 아이", r"\bsmil(ing|es)\b.*\b(child|kid|boy|girl|baby)|\b(child|kid|boy|girl|baby)\b.*\bsmil(ing|es)\b"),
    ("ppl-couple", "커플", r"\bcouple\b"),
    ("ppl-wheelchair", "휠체어", r"\bwheelchair"),
    ("ppl-suit", "정장 입은 남자", r"\bsuit\b|\btuxedo"),
    ("ppl-dress", "드레스 입은 여자", r"\bdress\b"),
    ("ppl-umbrella-rain", "비 오는 날 우산", r"\brain(y|ing)?\b.*\bumbrella|\bumbrella\b.*\brain(y|ing)?\b"),
    ("ppl-bench-sit", "벤치에 앉은 사람", r"\bsit(ting|s)? on (a |the )?(park )?bench"),
    ("ppl-skate-trick", "스케이트보드 묘기", r"\btrick\b|\bjump(ing|s)?\b.*\bskateboard|\bskateboard.*\bjump"),
    ("ppl-dog-walk", "개 산책시키는 사람", r"\bwalk(ing|s)? (a |the |his |her |their |two )?dogs?\b"),
    # 동물 행동·관계
    ("ani-dog-run", "뛰어노는 강아지", r"\bdogs?\b.*\b(run(ning|s)?|play(ing|s)?)\b|\b(running|playing)\b.*\bdogs?\b"),
    ("ani-dog-catch", "공 물어오는 개", r"\bdog\b.*\b(catch(ing|es)?|fetch|mouth)\b"),
    ("ani-cat-laptop", "노트북 위 고양이", r"\bcat\b.*\b(laptop|keyboard|computer)|\b(laptop|keyboard|computer)\b.*\bcat\b"),
    ("ani-cat-sink", "세면대 안 고양이", r"\bcat\b.*\bsink|\bsink\b.*\bcat\b"),
    ("ani-cat-bag", "가방에 들어간 고양이", r"\bcat\b.*\b(bag|suitcase|luggage|box)\b"),
    ("ani-baby-ele", "아기 코끼리", r"\bbaby elephants?|\belephant calf|\b(small|young|little) elephant"),
    ("ani-mother-baby", "엄마와 새끼 동물", r"\b(mother|mom|adult)\b.*\b(baby|calf|young|babies)\b|\bbaby (giraffe|zebra|animal|cow|sheep)"),
    ("ani-giraffe-eat", "나뭇잎 먹는 기린", r"\bgiraffes?\b.*\b(eat(ing|s)?|feed(ing|s)?|leaves)\b"),
    ("ani-bird-fly", "날고 있는 새", r"\bbirds?\b.*\bfl(ying|ies|y)\b|\bfl(ying|ies)\b.*\bbirds?\b"),
    ("ani-seagull", "갈매기", r"\bseagulls?|\bgulls?\b"),
    ("ani-duck", "오리", r"\bducks?\b|\bgeese|\bgoose"),
    ("ani-pigeon", "비둘기", r"\bpigeons?|\bdoves?\b"),
    ("ani-horse-cart", "마차", r"\bcarriage|\bhorse(-| )drawn|\bwagon\b"),
    ("ani-cow-street", "길 위의 소", r"\bcows?\b.*\b(street|road)\b|\b(street|road)\b.*\bcows?\b"),
    ("ani-dog-frisbee-beach", "바닷가에서 노는 개", r"\bdogs?\b.*\b(ocean|waves|surf|sand)\b"),
    # 날씨·빛·사진 느낌
    ("mood-rain", "비 오는 날", r"\brain(y|ing)?\b|\bwet\b"),
    ("mood-fog", "안개 낀 날", r"\bfog(gy)?\b|\bmist(y)?\b|\bhaz(e|y)\b"),
    ("mood-sunset", "해질녘", r"\bsunset|\bdusk\b|\bsunrise|\bsun ?set"),
    ("mood-bw", "흑백 사진", r"\bblack and white (photo|picture|image|shot)"),
    ("mood-old", "옛날 사진", r"\b(old|vintage|antique) (photo|picture|photograph)|\bsepia"),
    ("mood-cloudy", "흐린 하늘", r"\bcloudy|\bovercast|\bgr[ae]y sky"),
    ("mood-blue-sky", "맑은 하늘", r"\b(clear|bright) blue sky|\bblue sky\b"),
    ("mood-mirror", "거울에 비친 모습", r"\bmirror"),
    ("mood-reflection", "물에 비친 반영", r"\breflect(ion|ed|s|ing)\b"),
    ("mood-rainbow", "무지개", r"\brainbow"),
    ("mood-balloon", "열기구", r"\bhot air balloon"),
    # 장소·건물
    ("pl-fireplace", "벽난로", r"\bfireplace"),
    ("pl-stairs", "계단", r"\bstairs\b|\bstaircase|\bsteps\b"),
    ("pl-bridge", "다리", r"\bbridge\b"),
    ("pl-clocktower", "시계탑", r"\bclock tower|\btower\b.*\bclock|\bclock\b.*\btower"),
    ("pl-church", "성당", r"\bchurch|\bcathedral"),
    ("pl-tall-bldg", "고층 빌딩", r"\bskyscraper|\btall buildings?|\bhigh ?rise"),
    ("pl-subway", "지하철", r"\bsubway|\bmetro\b|\bunderground\b"),
    ("pl-parking", "주차장", r"\bparking lot|\bparking garage|\bparked cars"),
    ("pl-construction", "공사장", r"\bconstruction"),
    ("pl-desert", "사막", r"\bdesert"),
    ("pl-garden", "정원", r"\bgarden"),
    ("pl-playground", "놀이터", r"\bplayground"),
    ("pl-stadium", "관중석", r"\bstadium|\bspectators|\bstands\b|\bcrowd watch"),
    ("pl-tent", "텐트", r"\btents?\b"),
    ("pl-ski-lift", "스키 리프트", r"\bski lift|\bchair ?lift"),
    ("pl-beach-umbrella", "해변 파라솔", r"\bbeach\b.*\bumbrellas?|\bumbrellas?\b.*\bbeach"),
    ("pl-empty-street", "한적한 거리", r"\bempty (street|road|city)|\bdeserted"),
    ("pl-traffic", "꽉 막힌 도로", r"\btraffic\b|\bbusy (street|road|intersection)"),
    ("pl-shop-window", "가게 앞", r"\bstore ?front|\bshop window|\bstore window|\boutside (a |the )?(store|shop)"),
    ("pl-hotel-room", "호텔 방", r"\bhotel room|\bhotel\b"),
    ("pl-messy-room", "어질러진 방", r"\bmessy|\bcluttered"),
    ("pl-bookshelf", "책장", r"\bbookshel(f|ves)|\bbook ?cases?"),
    ("pl-two-monitors", "모니터 두 대", r"\b(two|dual|multiple) (computer )?(monitors|screens)"),
    ("pl-white-bath", "하얀 욕실", r"\bwhite (bathroom|tiles?|toilet and)|\ball white\b.*\bbathroom"),
    ("pl-wood-table", "나무 테이블", r"\bwooden (table|desk|bench)"),
    # 탈것
    ("veh-double-decker", "이층 버스", r"\bdouble ?(-| )?decker"),
    ("veh-firetruck", "소방차", r"\bfire ?(truck|engine)"),
    ("veh-taxi", "택시", r"\btaxis?\b|\bcabs?\b"),
    ("veh-police-moto", "경찰 오토바이", r"\bpolice\b.*\b(motorcycle|motorbike)s?|\b(motorcycle|motorbike)s?\b.*\bpolice"),
    ("veh-sailboat", "요트", r"\bsail ?boats?|\bsailing\b|\byachts?\b"),
    ("veh-canoe", "카누", r"\bcanoes?|\bkayak"),
    ("veh-plane-window", "비행기 창밖", r"\b(window|wing) of (a |an |the )?(plane|airplane|jet)|\bairplane wing"),
    ("veh-inside-bus", "버스 안", r"\binside (a |the |of a |of the )?(bus|train|subway)"),
    ("veh-old-car", "클래식 카", r"\b(old|vintage|antique|classic) (car|truck)s?"),
    ("veh-moto-parked", "줄지어 세워진 오토바이", r"\b(row|line) of (motorcycles|motorbikes|scooters)|\bmotorcycles parked"),
    # 음식·음료
    ("food-watermelon", "수박", r"\bwatermelon"),
    ("food-strawberry", "딸기", r"\bstrawberr"),
    ("food-coffee", "커피 한 잔", r"\bcoffee"),
    ("food-beer", "맥주", r"\bbeers?\b"),
    ("food-burger", "햄버거", r"\b(ham)?burgers?\b"),
    ("food-fries", "감자튀김", r"\bfries\b|\bfrench fries"),
    ("food-salad", "샐러드", r"\bsalad"),
    ("food-soup", "수프", r"\bsoup"),
    ("food-breakfast", "아침 식사", r"\bbreakfast"),
    ("food-dessert", "디저트", r"\bdesserts?\b|\bpastr(y|ies)|\bcupcakes?"),
    ("food-veggies", "채소", r"\bvegetables?|\bveggies"),
    ("food-meat", "고기 요리", r"\bmeat\b|\bsteak|\bchicken\b"),
    ("food-rice", "밥", r"\brice\b"),
    ("food-pizza-slice", "피자 한 조각", r"\bslice of pizza|\bpizza slice"),
    ("food-lunchbox", "도시락", r"\blunch ?box|\bbento|\bcontainers? (of|with) food|\bplastic containers?"),
    ("food-bouquet", "꽃다발", r"\bbouquet|\bbunch of flowers"),
    ("food-christmas", "크리스마스", r"\bchristmas"),
    ("food-toys", "장난감", r"\btoys?\b"),
    ("food-wine-bottle", "와인 병", r"\bbottles? of wine|\bwine bottles?"),
]


def main() -> None:
    ann, out_path = sys.argv[1], sys.argv[2]
    known = sys.argv[3] if len(sys.argv) > 3 else None
    with open(f"{ann}/captions_val2017.json", encoding="utf-8") as f:
        caps = json.load(f)
    captions = defaultdict(list)
    for a in caps["annotations"]:
        captions[a["image_id"]].append(str(a["caption"]).lower())
    covered = set()
    if known:
        with open(known, encoding="utf-8") as f:
            for q in json.load(f)["queries"]:
                covered.update(q["relevant"])
    out, skipped = [], []
    for qid, ko, pat in HELDOUT:
        r = re.compile(pat)
        rel = sorted(i for i, cs in captions.items() if sum(1 for c in cs if r.search(c)) >= MIN_CAPTIONS)
        if not (3 <= len(rel) <= MAX_REL):
            skipped.append((qid, len(rel)))
            continue
        out.append({"id": "H-" + qid, "kind": "H-" + qid.split("-")[0], "ko": ko, "en": None, "pattern": pat, "relevant": rel,
                    "uncoveredShare": round(sum(1 for i in rel if i not in covered) / len(rel), 3)})
    meta = {"source": "COCO val2017 captions (annotators); queries written by hand for S2-04 held-out, see tools/qa/make_coco_heldout.py",
            "rule": f">= {MIN_CAPTIONS} of 5 captions match the pattern; 3..{MAX_REL} images", "queries": len(out), "skipped": skipped}
    with open(out_path, "w", encoding="utf-8", newline="\n") as f:
        json.dump({"meta": meta, "queries": out}, f, ensure_ascii=False, separators=(",", ":"))
    print(json.dumps(meta, ensure_ascii=False))


if __name__ == "__main__":
    main()
