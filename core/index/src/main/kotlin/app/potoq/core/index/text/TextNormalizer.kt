package app.potoq.core.index.text

import java.text.Normalizer

/**
 * 글자 검색 정규화(ARCHITECTURE 2.5 "글자 색인"): NFKC → 소문자 → 글자·숫자만 남김(공백·구두점·기호 제거,
 * "48,000" → "48000"). 색인과 질의가 같은 함수를 쓴다. 순수 Kotlin.
 */
object TextNormalizer {
    fun normalize(text: String): String {
        val n = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase()
        val sb = StringBuilder(n.length)
        var i = 0
        while (i < n.length) {
            val cp = n.codePointAt(i)
            if (Character.isLetterOrDigit(cp)) sb.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        return sb.toString()
    }

    /** 연속 2글자 조각(코드 포인트 기준). 1글자면 그 글자 하나. 중복 제거, 순서 유지. */
    fun bigrams(norm: String): List<String> {
        val cps = norm.codePoints().toArray()
        if (cps.isEmpty()) return emptyList()
        if (cps.size == 1) return listOf(String(cps, 0, 1))
        val out = LinkedHashSet<String>()
        for (i in 0 until cps.size - 1) out += String(cps, i, 2)
        return out.toList()
    }

    /** FTS `grams` 열 값. */
    fun gramsColumn(norm: String): String = bigrams(norm).joinToString(" ")

    /** FTS MATCH 식: 조각마다 따옴표(OR 는 [any]=true). */
    fun matchExpression(grams: List<String>, any: Boolean): String =
        grams.joinToString(if (any) " OR " else " ") { "\"" + it.replace("\"", "") + "\"" }
}
