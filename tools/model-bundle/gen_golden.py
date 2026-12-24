"""토크나이저 골든 세트: 질의 문자열과 PC transformers 결과(id 64개)를 만든다.
앱 테스트는 같은 queries.txt를 앱 토크나이저로 돌려 golden_ids.txt와 100% 일치해야 한다.
사용: uv run --project tools/model-bundle python -I tools/model-bundle/gen_golden.py models/siglip2-hf-tokenizer core/ml/src/androidTest/assets/tokenizer-golden
"""
import sys, os, random
from transformers import AutoTokenizer

tok = AutoTokenizer.from_pretrained(sys.argv[1])
out = sys.argv[2]; os.makedirs(out, exist_ok=True)
random.seed(7)
base = ["눈사람 만든 날", "우유 영수증", "타일 들뜸", "감가상각", "서울우유", "작년 바다에서 찍은 강아지", "빨간 차",
        "생일 케이크 촛불", "벚꽃", "말차 파르페", "딸기라떼", "그라인더 고장", "실리콘 곰팡이", "수영장 튜브", "잠자는 아기",
        "우산 쓰고 걷는 뒷모습", "창가 자리에서 찍은 라멘", "빨간 원피스 입은 아이", "욕실 바닥 배수구 배관",
        "위에서 찍은 브런치 한 상", "세금계산서", "도시락 지참", "반품", "카톡 대화 캡처", "예방접종 수첩", "근무표",
        "matcha parfait", "rain umbrella", "ラーメン", "ラーメン屋の看板", "東京タワー", "accounting", "고양이 짤", "고양이 밈",
        "A Photo Of A DOG", "  leading and trailing  ", "tab\tseparated", "multi   space", "", " ", "1234567890",
        "₩48,000 합계", "SKU-AB12/34", "e-mail: test@example.com", "😀🐶🍜", "café naïve résumé", "ΣΟΦΙΑ ΟΔΟΣ",
        "Straße", "İstanbul", "ǅ titlecase", "한글English混合テキスト123", "ㅋㅋㅋㅋ", "ㄱㄴㄷ", "가나다라마바사아자차카타파하" * 6,
        "very long english sentence " * 20, "\u200b zero width", "full\u3000width\u3000space", "ｆｕｌｌｗｉｄｔｈ ＡＢＣ"]
pool = list("가나다라마바사아자차카타파하강아지고양이영수증사진바다산abcdefghijklmnopqrstuvwxyzABCXYZ0123456789 .,!?-_()あいうえおカタカナ漢字")
qs = list(base)
for _ in range(1500):
    n = random.randint(1, 40)
    qs.append("".join(random.choice(pool) for _ in range(n)))
qs = [q.replace("\n", " ") for q in qs]
with open(f"{out}/queries.txt", "w", encoding="utf-8", newline="\n") as f:
    f.write("\n".join(qs) + "\n")
with open(f"{out}/golden_ids.txt", "w", encoding="utf-8", newline="\n") as f:
    for q in qs:
        ids = tok(q.lower(), padding="max_length", max_length=64, truncation=True)["input_ids"]
        f.write(" ".join(map(str, ids)) + "\n")
print(len(qs), "queries")
