package app.potoq.core.index.rank

import kotlin.math.exp
import kotlin.math.ln

/**
 * 검색 순위 상수(ARCHITECTURE 2.5). 모두 QA 측정(PRD 8장)으로 조정한다. 순수 Kotlin(PC 재현용).
 *
 * - 의미 점수 p = sigmoid(logitScale·cos + logitBias) — SigLIP2 자체 상수.
 * - 결합 score = max(p, 글자 가산). 글자 가산 = 연속 일치 [contiguousBoost], 부분 일치 [partialBoost]·조각 일치율.
 * - [foldBelow] 미만은 "그 밖의 결과"(S-03). 단 점수 상위 [alwaysShowTop] 장은 [showFloor] 이상이면 첫 화면에 둔다:
 *   SigLIP2 상수는 영어 기준이라 한국어 질의는 p 가 낮게 나와 거의 다 접혔다(COCO 5천 장 첫 화면 Hit@10 ko 0.38 → 0.84,
 *   en 0.83 → 0.98; HIT10.md). 관련 사진이 없는 질의에서 늘어나는 건 최대 [alwaysShowTop] 장.
 *   [minPartialRatio] 미만의 부분 일치는 버린다.
 * - 질의를 넣을 문장 틀: 한글이 든 질의는 [koreanTemplates], 그 밖은 [promptTemplates]. 여러 개면 벡터 평균(앙상블). `{q}` 자리에 질의.
 *   한국어는 영어 틀 "a photo of {q}" 가 가장 낫다(CYCLE2 S2-04, COCO 5천 장 PC: 첫 화면 Hit@10 0.84 → 0.94,
 *   첫 3장 오답 0.25 → 0.16; 1천 장 0.65 → 0.88 · 0.38 → 0.16; 영어는 "{q}" 그대로가 최선. HIT10.md).
 */
data class RankingConfig(
    val logitScale: Float = 112.669f,
    val logitBias: Float = -16.7717f,
    val contiguousBoost: Float = 0.9f,
    val partialBoost: Float = 0.6f,
    val memoBoost: Float = 0.9f,
    /** 파일명 일치(기본 카메라·캡처 이름의 숫자를 뺀 나머지에서). 글자·의미 근거보다 약하게(리뷰 M4). */
    val filenameBoost: Float = 0.5f,
    val minPartialRatio: Float = 0.5f,
    val foldBelow: Float = 0.05f,
    val alwaysShowTop: Int = 10,
    val showFloor: Float = 0.005f,
    val semanticTopK: Int = 500,
    val textLimit: Int = 2000,
    val promptTemplates: List<String> = listOf("{q}"),
    val koreanTemplates: List<String> = listOf("a photo of {q}"),
) {
    fun probability(cos: Float): Float = (1.0 / (1.0 + exp(-(logitScale * cos + logitBias).toDouble()))).toFloat()

    /** p 가 [foldBelow] 가 되는 코사인(브루트포스 최소 점수로 쓴다 — 그 밖의 결과 아래쪽 끝). */
    fun cosineAt(p: Float): Float = ((ln(p / (1 - p)) - logitBias) / logitScale)

    fun prompts(query: String): List<String> {
        val q = query.trim()
        return (if (q.any(::isHangul)) koreanTemplates else promptTemplates).map { it.replace("{q}", q) }
    }

    private fun isHangul(c: Char) = c in '\uAC00'..'\uD7A3' || c in '\u1100'..'\u11FF' || c in '\u3130'..'\u318F'

    companion object {
        val DEFAULT = RankingConfig()
    }
}
