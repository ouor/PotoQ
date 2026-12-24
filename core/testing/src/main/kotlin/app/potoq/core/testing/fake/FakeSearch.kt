package app.potoq.core.testing.fake

import app.potoq.core.model.MatchKind
import app.potoq.core.model.TextSnippet

/** Fake 검색 점수. 실제 순위 규칙(2.5)의 모양만 흉내 낸다: score = max(의미, 글자 가산). */
internal object FakeSearch {

    fun normalize(text: String) = text.lowercase().filterNot { it.isWhitespace() || it == ',' || it == '.' }

    /** 글자·메모·파일명 일치 여부(분석 전에도 동작하는 부분 중 OCR 제외 = 파일명). */
    fun textMatches(m: FakeMedia, text: String): Boolean {
        if (text.isBlank()) return false
        val q = normalize(text)
        return m.ocr?.let { normalize(it).contains(q) } == true || topicMatches(m, text)
    }

    fun topicMatches(m: FakeMedia, text: String): Boolean {
        val words = text.lowercase().split(' ').filter { it.isNotBlank() }
        return FakeTopics.keywords[m.topic].any { kw -> words.any { w -> w.contains(kw) || kw.contains(w) && w.length >= 2 } }
    }

    data class Score(val score: Float, val matched: Set<MatchKind>, val snippet: TextSnippet?)

    fun score(m: FakeMedia, text: String, semantic: Boolean, ocrDone: Boolean, memo: String?): Score {
        val q = normalize(text)
        val matched = mutableSetOf<MatchKind>()
        var best = 0f
        var snippet: TextSnippet? = null
        if (semantic) {
            val jitter = ((m.id * 2654435761L) ushr 40 and 0xFF) / 255f
            val s = if (topicMatches(m, text)) 0.55f + 0.4f * jitter else 0.08f * jitter
            if (s > 0.3f) matched += MatchKind.SEMANTIC
            best = s
        }
        val ocr = m.ocr
        if (ocrDone && ocr != null && q.isNotEmpty()) {
            val norm = normalize(ocr)
            val boost = when {
                norm.contains(q) -> 0.9f
                else -> {
                    val grams = q.windowed(2)
                    if (grams.isEmpty()) 0f else 0.6f * grams.count { norm.contains(it) } / grams.size
                }
            }
            if (boost >= 0.3f) {
                matched += MatchKind.OCR_TEXT
                snippet = snippetFor(ocr, text)
            }
            best = maxOf(best, boost)
        }
        if (memo != null && q.isNotEmpty() && normalize(memo).contains(q)) {
            matched += MatchKind.MEMO
            best = maxOf(best, 0.9f)
        }
        if (q.isNotEmpty() && normalize(m.displayName).contains(q)) {
            matched += MatchKind.FILENAME
            best = maxOf(best, 0.7f)
        }
        return Score(best, matched, snippet)
    }

    private fun snippetFor(ocr: String, text: String): TextSnippet {
        val line = ocr.replace('\n', ' ')
        val first = text.split(' ').firstOrNull { it.isNotBlank() } ?: return TextSnippet(line, emptyList())
        val at = line.indexOf(first)
        return TextSnippet(line, if (at >= 0) listOf(at until at + first.length) else emptyList())
    }
}
