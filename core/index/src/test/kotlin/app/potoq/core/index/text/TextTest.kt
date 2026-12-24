package app.potoq.core.index.text

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TextTest {
    @Test fun normalize() {
        assertThat(TextNormalizer.normalize("합계 48,000원!")).isEqualTo("합계48000원")
        assertThat(TextNormalizer.normalize("ＳＫＵ-AB12/34")).isEqualTo("skuab1234")
        assertThat(TextNormalizer.normalize("  \t")).isEmpty()
    }

    @Test fun bigrams() {
        assertThat(TextNormalizer.bigrams("서울우유")).containsExactly("서울", "울우", "우유").inOrder()
        assertThat(TextNormalizer.bigrams("우")).containsExactly("우")
        assertThat(TextNormalizer.matchExpression(listOf("우유"), any = false)).isEqualTo("\"우유\"")
    }

    @Test fun matchContiguousAndPartial() {
        val doc = TextNormalizer.normalize("서울우유 1L 2,500원 합계 48,000원")
        assertThat(TextMatcher.match(TextNormalizer.normalize("우유"), doc)!!.contiguous).isTrue()
        assertThat(TextMatcher.match(TextNormalizer.normalize("48,000"), doc)!!.contiguous).isTrue()
        val partial = TextMatcher.match(TextNormalizer.normalize("서울 커피"), doc)!!
        assertThat(partial.contiguous).isFalse()
        assertThat(partial.gramRatio).isWithin(1e-6f).of(1f / 3)
        assertThat(TextMatcher.match("강아지", doc)).isNull()
    }

    @Test fun snippetHighlightsInRaw() {
        val raw = "포톡상회 거래명세서\n서울우유 1L 2,500원\n합계 48,000원"
        val s = TextMatcher.snippet(raw, TextNormalizer.normalize("48000"), maxLen = 20)!!
        val h = s.highlights.single()
        assertThat(s.text.substring(h.first, h.last + 1)).isEqualTo("48,000")
        assertThat(s.text.length).isAtMost(20)
    }
}
