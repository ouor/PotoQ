package app.potoq.core.index.text

import app.potoq.core.model.TextSnippet

/**
 * 글자 일치 정도와 미리보기(S-02). 정규화 문자열 기준으로 판단하고, 미리보기는 원문에서 잘라 강조한다.
 *
 * - 연속 일치: 정규화 원문에 정규화 질의가 그대로 들어 있음 → [Match.contiguous].
 * - 부분 일치: 질의 2글자 조각 중 문서에 있는 비율 → [Match.gramRatio].
 */
object TextMatcher {
    data class Match(val contiguous: Boolean, val gramRatio: Float)

    fun match(queryNorm: String, docNorm: String): Match? {
        if (queryNorm.isEmpty() || docNorm.isEmpty()) return null
        if (docNorm.contains(queryNorm)) return Match(true, 1f)
        val q = TextNormalizer.bigrams(queryNorm)
        if (q.size <= 1) return null
        val hit = q.count { docNorm.contains(it) }
        return if (hit == 0) null else Match(false, hit.toFloat() / q.size)
    }

    /**
     * 원문 [raw] 에서 질의 글자(정규화 기준)가 나오는 곳 주변을 [maxLen] 자 안으로 잘라 강조 범위를 붙인다.
     * 원문 ↔ 정규화 위치는 글자 단위로 대응시킨다(지워진 공백·구두점은 건너뜀).
     */
    fun snippet(raw: String, queryNorm: String, maxLen: Int = 40): TextSnippet? {
        if (queryNorm.isEmpty()) return null
        val map = ArrayList<Int>(raw.length) // norm index → raw index
        val norm = StringBuilder()
        for ((ri, ch) in raw.withIndex()) {
            val n = TextNormalizer.normalize(ch.toString())
            for (c in n) {
                map += ri
                norm.append(c)
            }
        }
        val at = norm.indexOf(queryNorm)
        if (at < 0) return null
        val startRaw = map[at]
        val endRaw = map[at + queryNorm.length - 1] + 1
        val pad = ((maxLen - (endRaw - startRaw)) / 2).coerceAtLeast(0)
        var from = (startRaw - pad).coerceAtLeast(0)
        val to = (from + maxLen).coerceAtMost(raw.length).coerceAtLeast(endRaw)
        from = (to - maxLen).coerceAtLeast(0).coerceAtMost(startRaw)
        val text = raw.substring(from, to).replace('\n', ' ')
        return TextSnippet(text, listOf((startRaw - from) until (endRaw - from)))
    }
}
