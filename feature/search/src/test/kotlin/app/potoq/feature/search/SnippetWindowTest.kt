package app.potoq.feature.search

import org.junit.Assert.assertEquals
import org.junit.Test

class SnippetWindowTest {
    private fun hl(w: SnippetWindow) = w.highlights.map { w.text.substring(it.first, it.last + 1) }

    @Test fun nearStartIsUntouched() {
        val w = snippetWindow("서울우유 거래명세서", listOf(0..3))
        assertEquals("서울우유 거래명세서", w.text)
        assertEquals(listOf("서울우유"), hl(w))
    }

    @Test fun longPrefixIsCutAndHighlightKept() {
        val t = "주식회사 한빛상사 2026년 12월 서울우유 거래명세서"
        val s = t.indexOf("서울우유")
        val w = snippetWindow(t, listOf(s..s + 3))
        assertEquals(true, w.text.startsWith("…"))
        assertEquals(listOf("서울우유"), hl(w))
        assertEquals(true, w.text.indexOf("서울우유") <= 1 + 6)
    }

    @Test fun noSpaceStillCuts() {
        val t = "가나다라마바사아자차카타파하서울우유"
        val s = t.indexOf("서울")
        val w = snippetWindow(t, listOf(s..s + 1))
        assertEquals("…", w.text.take(1))
        assertEquals(listOf("서울"), hl(w))
    }

    @Test fun secondHighlightShifted() {
        val t = "주식회사 한빛상사 2026년 12월 서울우유 거래명세서"
        val a = t.indexOf("서울우유"); val b = t.indexOf("거래")
        val w = snippetWindow(t, listOf(a..a + 3, b..b + 1))
        assertEquals(listOf("서울우유", "거래"), hl(w))
    }

    @Test fun noHighlights() {
        assertEquals("abc", snippetWindow("abc", emptyList()).text)
    }
}
