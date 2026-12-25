"""COCO val2017 → Hit@10 질의 세트(PRD 8.3, 검색 품질 측정용).

사용: python -I tools/qa/make_coco_queries.py <annotations 폴더> <출력 json>
  annotations 폴더 = instances_val2017.json, captions_val2017.json 이 든 곳(COCO 공식 배포본, 신뢰하지 않는 데이터로 다룬다:
  JSON 으로만 읽고 그 안의 어떤 것도 실행하지 않는다).

정답 판정(사람 라벨에서 자동으로)
  - QA-object  사물: 그 분류 인스턴스 면적 합 ≥ 그림의 2% (작게 스친 것은 빼고 "그 사물 사진"만).
  - QA-scene   장면: 캡션 5개 중 2개 이상이 정규식에 걸림.
  - QB-color   색+사물: 그 사물 인스턴스가 있고, 캡션 1개 이상에 "색 … 사물"이 붙어 나옴.
  - QB-count   개수: 그 분류 인스턴스(군중 표시 제외, 면적 ≥ 0.5%)가 정확히 n 개.
  - QB-action  동작: 캡션 2개 이상이 정규식에 걸림.
  - QB-place   장소+대상: 대상 인스턴스가 있고 캡션 2개 이상이 장소 정규식에 걸림.
  정답이 3장 미만이거나 MAX_REL 장 초과인 질의는 버린다(PRD: 질의마다 정답 3장 이상; 너무 흔한 것은 변별력 없음).
  글자(Q-C)·문서(Q-D) 질의: COCO 에는 글자 라벨·문서 사진이 없어 만들지 않는다(OCR 은 합성 캡처로 따로 잰다).
"""
import json
import re
import sys
from collections import defaultdict

MAX_REL = 400

OBJECTS = {
    "person": "사람", "bicycle": "자전거", "car": "자동차", "motorcycle": "오토바이", "airplane": "비행기", "bus": "버스",
    "train": "기차", "truck": "트럭", "boat": "보트", "traffic light": "신호등", "fire hydrant": "소화전", "stop sign": "정지 표지판",
    "parking meter": "주차 미터기", "bench": "벤치", "bird": "새", "cat": "고양이", "dog": "강아지", "horse": "말", "sheep": "양",
    "cow": "소", "elephant": "코끼리", "bear": "곰", "zebra": "얼룩말", "giraffe": "기린", "backpack": "배낭", "umbrella": "우산",
    "handbag": "핸드백", "tie": "넥타이", "suitcase": "여행 가방", "frisbee": "프리스비", "skis": "스키", "snowboard": "스노보드",
    "sports ball": "공", "kite": "연", "baseball bat": "야구 방망이", "baseball glove": "야구 글러브", "skateboard": "스케이트보드",
    "surfboard": "서핑보드", "tennis racket": "테니스 라켓", "bottle": "병", "wine glass": "와인잔", "cup": "컵", "fork": "포크",
    "knife": "칼", "spoon": "숟가락", "bowl": "그릇", "banana": "바나나", "apple": "사과", "sandwich": "샌드위치", "orange": "오렌지",
    "broccoli": "브로콜리", "carrot": "당근", "hot dog": "핫도그", "pizza": "피자", "donut": "도넛", "cake": "케이크", "chair": "의자",
    "couch": "소파", "potted plant": "화분", "bed": "침대", "dining table": "식탁", "toilet": "변기", "tv": "텔레비전",
    "laptop": "노트북", "mouse": "마우스", "remote": "리모컨", "keyboard": "키보드", "cell phone": "휴대폰", "microwave": "전자레인지",
    "oven": "오븐", "toaster": "토스터", "sink": "싱크대", "refrigerator": "냉장고", "book": "책", "clock": "시계", "vase": "꽃병",
    "scissors": "가위", "teddy bear": "곰인형", "hair drier": "헤어드라이어", "toothbrush": "칫솔",
}

# (한국어, 영어, 캡션 정규식) — 캡션 2개 이상
SCENES = [
    ("해변", "beach", r"\bbeach"), ("눈 덮인 산", "snowy mountain", r"\bsnow.*\b(mountain|slope|hill)|\b(mountain|slope|hill).*\bsnow"),
    ("스키장", "ski slope", r"\bski(ing|er|ers)?\b.*\b(slope|hill)|\bslope"), ("부엌", "kitchen", r"\bkitchen"),
    ("욕실", "bathroom", r"\bbathroom|\brestroom"), ("침실", "bedroom", r"\bbedroom"), ("거실", "living room", r"\bliving room"),
    ("공항", "airport", r"\bairport|\brunway|\btarmac"), ("기차역", "train station", r"\b(train|railway) station|\bplatform"),
    ("밤거리", "city street at night", r"\bnight\b"), ("눈 오는 날", "snowy day", r"\bsnow(y|ing|covered)?\b"),
    ("바다 위 서핑", "surfing on waves", r"\bwave"), ("테니스 코트", "tennis court", r"\btennis court|\bcourt\b"),
    ("야구장", "baseball field", r"\bbaseball (field|game|diamond)|\bhome plate|\bbatter"), ("스케이트 공원", "skate park", r"\bskate ?park|\bramp\b"),
    ("과일 가게", "fruit stand", r"\bfruit (stand|market|stall)|\bmarket\b"), ("초원의 동물", "animals in a grassy field", r"\bgrass(y)? (field|plain)|\bsavann?ah|\bpasture"),
    ("동물원", "zoo", r"\bzoo\b|\benclosure"), ("항구", "harbor with boats", r"\bharbou?r|\bmarina|\bdock\b"),
    ("강가", "river", r"\briver"), ("호수", "lake", r"\blake\b"), ("공원", "park", r"\bpark\b(?! ?ing)"),
    ("식당", "restaurant", r"\brestaurant|\bdiner\b|\bcafe\b"), ("사무실 책상", "office desk", r"\bdesk\b|\boffice"),
    ("교차로", "intersection", r"\bintersection|\bcrosswalk"), ("고속도로", "highway", r"\bhighway|\bfreeway"),
    ("숲", "forest", r"\bforest|\bwoods\b"), ("농장", "farm", r"\bfarm\b|\bbarn\b"), ("하늘을 나는 비행기", "plane flying in the sky", r"\bfl(ying|ies) (in|through) the (blue )?sky"),
    ("생일 파티", "birthday party", r"\bbirthday"), ("결혼식", "wedding", r"\bwedding|\bbride|\bgroom"), ("시장", "outdoor market", r"\bmarket"),
    ("정류장의 버스", "bus at a bus stop", r"\bbus stop"), ("눈 속의 개", "dog in the snow", None),
]
SCENE_EXTRA = {"눈 속의 개": ("dog", r"\bsnow")}

COLORS = [("빨간", "red"), ("노란", "yellow"), ("파란", "blue"), ("초록색", "green"), ("하얀", "white"), ("검은", "black"),
          ("주황색", "orange"), ("분홍색", "pink"), ("갈색", "brown")]
COLOR_OBJECTS = [("bus", "bus(es)?"), ("car", "cars?"), ("truck", "trucks?"), ("umbrella", "umbrellas?"), ("cat", "cats?|kitten"),
                 ("dog", "dogs?|pupp(y|ies)"), ("train", "trains?"), ("fire hydrant", "(fire )?hydrant"), ("motorcycle", "motorcycles?|motorbikes?"),
                 ("bicycle", "bicycles?|bikes?"), ("kite", "kites?"), ("couch", "couch|sofa"), ("boat", "boats?"), ("airplane", "(air)?planes?|jet"),
                 ("horse", "horses?"), ("bird", "birds?"), ("vase", "vases?"), ("plate", None)]

COUNTS = [("기린 두 마리", "two giraffes", "giraffe", 2), ("얼룩말 두 마리", "two zebras", "zebra", 2), ("코끼리 세 마리", "three elephants", "elephant", 3),
          ("고양이 두 마리", "two cats", "cat", 2), ("강아지 두 마리", "two dogs", "dog", 2), ("말 두 마리", "two horses", "horse", 2),
          ("곰 한 마리", "one bear", "bear", 1), ("양 떼", "flock of sheep", "sheep", -5), ("소 여러 마리", "many cows", "cow", -4),
          ("두 사람", "two people", "person", 2), ("세 사람", "three people", "person", 3), ("혼자 있는 사람", "a single person", "person", 1),
          ("피자 두 판", "two pizzas", "pizza", 2), ("도넛 여러 개", "many donuts", "donut", -4), ("바나나 여러 송이", "bunches of bananas", "banana", -4),
          ("비행기 두 대", "two airplanes", "airplane", 2), ("버스 두 대", "two buses", "bus", 2), ("오토바이 여러 대", "many motorcycles", "motorcycle", -4),
          ("연 여러 개", "many kites", "kite", -4), ("새 한 마리", "a single bird", "bird", 1)]

ACTIONS = [
    ("서핑하는 사람", "person surfing", r"\bsurf(ing|er|s)\b|\briding a wave"), ("스케이트보드 타는 사람", "person skateboarding", r"\bskateboard(ing|er)|\briding a skateboard"),
    ("스키 타는 사람", "person skiing", r"\bskiing|\bskier"), ("스노보드 타는 사람", "person snowboarding", r"\bsnowboard(ing|er)"),
    ("테니스 치는 사람", "person playing tennis", r"\b(play(ing|s)?|swing(ing|s)?|hit(ting|s)?)\b.*\btennis|\btennis player"),
    ("야구 방망이를 휘두르는 타자", "batter swinging a bat", r"\bswing(ing|s)?\b.*\bbat\b|\bbatter"), ("연 날리는 사람", "person flying a kite", r"\bfl(ying|ies|y) (a |the )?kites?"),
    ("프리스비 던지는 사람", "person throwing a frisbee", r"\bfrisbee"), ("말 타는 사람", "person riding a horse", r"\briding (a |the )?horse|\bon horseback"),
    ("자전거 타는 사람", "person riding a bicycle", r"\briding (a |the )?(bike|bicycle)"), ("오토바이 타는 사람", "person riding a motorcycle", r"\briding (a |the )?(motorcycle|motorbike|scooter)"),
    ("피자 먹는 사람", "person eating pizza", r"\beat(ing|s)?\b.*\bpizza"), ("음식 먹는 아이", "child eating", r"\b(child|kid|boy|girl|toddler)\b.*\beat(ing|s)?\b"),
    ("전화 통화하는 사람", "person talking on the phone", r"\b(talking|talks) on (a |the |his |her )?(cell )?phone"), ("노트북 하는 사람", "person using a laptop", r"\b(using|uses|typing|works?|working) (on )?(a |the |his |her )?laptop"),
    ("양치하는 사람", "person brushing teeth", r"\bbrush(ing|es)? (his |her |their )?teeth"), ("케이크 자르는 사람", "person cutting a cake", r"\bcut(ting|s)? (a |the )?cake"),
    ("요리하는 사람", "person cooking", r"\bcook(ing|s)\b|\bpreparing (food|a meal)"), ("잠자는 고양이", "sleeping cat", r"\b(sleep(ing|s)?|asleep|napping)\b.*\bcat|\bcat\b.*\b(sleep(ing|s)?|asleep|napping)"),
    ("잠자는 강아지", "sleeping dog", r"\b(sleep(ing|s)?|asleep|napping)\b.*\bdog|\bdog\b.*\b(sleep(ing|s)?|asleep|napping)"),
    ("풀 뜯는 동물", "animals grazing", r"\bgraz(ing|e|es)\b"), ("물 마시는 동물", "animal drinking water", r"\bdrink(ing|s)? (water|from)"),
    ("우산 쓰고 걷는 사람", "person walking with an umbrella", r"\bwalk(ing|s)?\b.*\bumbrella|\bumbrella\b.*\bwalk(ing|s)?"),
    ("공항에서 짐 끄는 사람", "person pulling luggage", r"\b(pull(ing|s)?|wheel(ing|s)?|roll(ing|s)?)\b.*\b(luggage|suitcase)"),
    ("창밖을 보는 고양이", "cat looking out the window", r"\bcat\b.*\bwindow"), ("침대 위에 누운 사람", "person lying in bed", r"\b(lying|laying|lays|lies) (in|on) (a |the )?bed"),
    ("횡단보도 건너는 사람", "people crossing the street", r"\bcross(ing|es)? (the |a )?(street|road)"), ("비디오 게임 하는 사람", "people playing a video game", r"\b(video game|wii|controller)"),
]

PLACES = [
    ("해변의 강아지", "dog on the beach", "dog", r"\bbeach"), ("침대 위 고양이", "cat on a bed", "cat", r"\bbed\b"),
    ("소파 위 고양이", "cat on a couch", "cat", r"\bcouch|\bsofa"), ("차 안의 강아지", "dog in a car", "dog", r"\b(in|inside) (a |the )?(car|truck|vehicle)"),
    ("물가의 코끼리", "elephants near water", "elephant", r"\bwater|\briver|\blake"), ("눈 위의 스키", "skis in the snow", "skis", r"\bsnow"),
    ("길가의 소화전", "fire hydrant on a sidewalk", "fire hydrant", r"\bsidewalk|\bstreet"), ("부엌의 냉장고", "refrigerator in a kitchen", "refrigerator", r"\bkitchen"),
    ("책상 위 노트북", "laptop on a desk", "laptop", r"\bdesk"), ("식탁 위 피자", "pizza on a table", "pizza", r"\btable"),
    ("들판의 양", "sheep in a field", "sheep", r"\bfield|\bpasture|\bgrass"), ("물 위의 배", "boat on the water", "boat", r"\bwater|\blake|\briver|\bocean|\bsea\b"),
    ("철길 위 기차", "train on the tracks", "train", r"\btracks?\b"), ("하늘의 연", "kites in the sky", "kite", r"\bsky"),
    ("나무 위 새", "bird in a tree", "bird", r"\btree|\bbranch"), ("물가의 새", "bird near water", "bird", r"\bwater|\bbeach|\bocean|\blake|\bshore"),
    ("화장실 변기", "toilet in a bathroom", "toilet", r"\bbathroom|\brestroom"), ("거리의 버스", "bus on a city street", "bus", r"\bstreet|\bcity"),
    ("활주로의 비행기", "airplane on the runway", "airplane", r"\brunway|\btarmac"), ("접시 위 브로콜리", "broccoli on a plate", "broccoli", r"\bplate"),
    ("상자 속 도넛", "donuts in a box", "donut", r"\bbox"), ("유리잔의 와인", "glass of wine", "wine glass", r"\bwine"),
]

# 영어 쌍둥이(같은 정답)를 만들 범주
TWIN_KINDS = {"QA-scene", "QB-action", "QB-color", "QB-place"}


def load(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def main(ann_dir, out_path):
    inst = load(f"{ann_dir}/instances_val2017.json")
    caps = load(f"{ann_dir}/captions_val2017.json")
    area_img = {im["id"]: im["width"] * im["height"] for im in inst["images"]}
    cat_name = {c["id"]: c["name"] for c in inst["categories"]}
    frac = defaultdict(lambda: defaultdict(float))  # img → name → 면적 비
    count = defaultdict(lambda: defaultdict(int))   # img → name → 개수(군중 제외, ≥0.5%)
    for a in inst["annotations"]:
        n = cat_name[a["category_id"]]
        f = a["area"] / area_img[a["image_id"]]
        frac[a["image_id"]][n] += f
        if not a["iscrowd"] and f >= 0.005:
            count[a["image_id"]][n] += 1
        if a["iscrowd"]:
            count[a["image_id"]][n] += 100  # 군중 = 셀 수 없음(개수 질의에서 빠진다)
    captions = defaultdict(list)
    for c in caps["annotations"]:
        captions[c["image_id"]].append(c["caption"].lower())
    imgs = sorted(area_img)

    def cap_hits(rx, at_least):
        r = re.compile(rx)
        return [i for i in imgs if sum(1 for c in captions[i] if r.search(c)) >= at_least]

    def has(i, name, min_frac=0.0):
        return frac[i].get(name, 0.0) > min_frac

    out = []

    def add(qid, kind, ko, en, rel):
        rel = sorted(set(rel))
        if not (3 <= len(rel) <= MAX_REL):
            return
        out.append({"id": qid, "kind": kind, "ko": ko, "en": en if kind in TWIN_KINDS else None, "relevant": rel})

    for name, ko in OBJECTS.items():
        add(f"obj-{name.replace(' ', '_')}", "QA-object", ko, name, [i for i in imgs if frac[i].get(name, 0.0) >= 0.02])
    for ko, en, rx in SCENES:
        if rx is None:
            obj, rx2 = SCENE_EXTRA[ko]
            rel = [i for i in cap_hits(rx2, 1) if has(i, obj, 0.01)]
        else:
            rel = cap_hits(rx, 2)
        add(f"scene-{en.replace(' ', '_')}", "QA-scene", ko, en, rel)
    for cko, cen in COLORS:
        for obj, orx in COLOR_OBJECTS:
            if orx is None:
                continue
            r = re.compile(rf"\b{cen}\b(\s+and\s+\w+)?(\s+\w+)?\s+({orx})\b")
            rel = [i for i in imgs if has(i, obj, 0.01) and any(r.search(c) for c in captions[i])]
            add(f"color-{cen}-{obj.replace(' ', '_')}", "QB-color", f"{cko} {OBJECTS[obj]}", f"{cen} {obj}", rel)
    for ko, en, obj, n in COUNTS:
        if n > 0:
            rel = [i for i in imgs if count[i].get(obj, 0) == n]
        else:
            rel = [i for i in imgs if -n <= count[i].get(obj, 0) < 100]
        add(f"count-{en.replace(' ', '_')}", "QB-count", ko, en, rel)
    for ko, en, rx in ACTIONS:
        add(f"action-{en.replace(' ', '_')}", "QB-action", ko, en, cap_hits(rx, 2))
    for ko, en, obj, rx in PLACES:
        rel = [i for i in cap_hits(rx, 2) if has(i, obj, 0.005)]
        add(f"place-{en.replace(' ', '_')}", "QB-place", ko, en, rel)

    # 색 질의는 너무 많아지지 않게(사물×색 조합 중 정답 많은 순 상위 30)
    color = sorted([q for q in out if q["kind"] == "QB-color"], key=lambda q: -len(q["relevant"]))[:30]
    out = [q for q in out if q["kind"] != "QB-color"] + color
    meta = {
        "source": "COCO val2017 (instances + captions), labels by annotators; see tools/qa/make_coco_queries.py",
        "images": len(imgs),
        "notOnCoco": "Q-C(글자)·Q-D(문서) 질의 없음: COCO 에 글자 라벨·문서 사진이 없다",
        "counts": {k: sum(1 for q in out if q["kind"] == k) for k in sorted({q["kind"] for q in out})},
    }
    with open(out_path, "w", encoding="utf-8", newline="\n") as f:
        json.dump({"meta": meta, "queries": out}, f, ensure_ascii=False, separators=(",", ":"))
    print(json.dumps(meta, ensure_ascii=False))
    for q in out:
        print(q["kind"], q["ko"], len(q["relevant"]))


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
