package app.potoq.core.index.query

import app.potoq.core.model.PeriodPreset
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Test

class QueryParserTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val parser = QueryParser({ zone }) { LocalDate.of(2026, 12, 25) } // 금요일

    private fun day(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    private fun range(q: String): Pair<LocalDate, LocalDate> {
        val p = parser.parse(q).period!!
        return day(p.range.startMs) to day(p.range.endMsExclusive)
    }

    @Test fun lastMonthReceipt() {
        val p = parser.parse("지난달 영수증")
        assertThat(p.period!!.preset).isEqualTo(PeriodPreset.LAST_MONTH)
        assertThat(p.remainingText).isEqualTo("영수증")
        assertThat(range("지난달 영수증")).isEqualTo(LocalDate.of(2026, 11, 1) to LocalDate.of(2026, 12, 1))
        assertThat(p.period!!.sourceStart).isEqualTo(0)
        assertThat(p.period!!.sourceEndExclusive).isEqualTo(3)
    }

    @Test fun relativeDays() {
        assertThat(range("오늘")).isEqualTo(LocalDate.of(2026, 12, 25) to LocalDate.of(2026, 12, 26))
        assertThat(range("어제 카페")).isEqualTo(LocalDate.of(2026, 12, 24) to LocalDate.of(2026, 12, 25))
        assertThat(range("이번 주")).isEqualTo(LocalDate.of(2026, 12, 21) to LocalDate.of(2026, 12, 28))
        assertThat(range("지난주")).isEqualTo(LocalDate.of(2026, 12, 14) to LocalDate.of(2026, 12, 21))
    }

    @Test fun yearsAndMonths() {
        assertThat(parser.parse("작년 바다에서 찍은 강아지").period!!.preset).isEqualTo(PeriodPreset.LAST_YEAR)
        assertThat(parser.parse("작년 바다에서 찍은 강아지").remainingText).isEqualTo("바다에서 찍은 강아지")
        assertThat(range("작년에 간 제주")).isEqualTo(LocalDate.of(2025, 1, 1) to LocalDate.of(2026, 1, 1))
        assertThat(parser.parse("작년에 간 제주").remainingText).isEqualTo("간 제주")
        assertThat(range("3월 벚꽃")).isEqualTo(LocalDate.of(2026, 3, 1) to LocalDate.of(2026, 4, 1))
        assertThat(range("2023년 3월")).isEqualTo(LocalDate.of(2023, 3, 1) to LocalDate.of(2023, 4, 1))
        assertThat(range("작년 12월")).isEqualTo(LocalDate.of(2025, 12, 1) to LocalDate.of(2026, 1, 1))
        assertThat(range("2023년 여행")).isEqualTo(LocalDate.of(2023, 1, 1) to LocalDate.of(2024, 1, 1))
        assertThat(parser.parse("재작년").period!!.preset).isEqualTo(PeriodPreset.YEAR_BEFORE_LAST)
    }

    @Test fun seasons() {
        assertThat(range("작년 겨울 눈사람")).isEqualTo(LocalDate.of(2025, 12, 1) to LocalDate.of(2026, 3, 1))
        assertThat(range("겨울")).isEqualTo(LocalDate.of(2026, 12, 1) to LocalDate.of(2027, 3, 1))
        assertThat(range("여름 수영장")).isEqualTo(LocalDate.of(2026, 6, 1) to LocalDate.of(2026, 9, 1))
    }

    @Test fun notPeriods() {
        assertThat(parser.parse("여름옷").period).isNull()
        assertThat(parser.parse("봄동 무침").period).isNull()
        assertThat(parser.parse("오늘의집 주문").period).isNull()
        assertThat(parser.parse("SKU-AB12").period).isNull()
        assertThat(parser.parse("우유 영수증").remainingText).isEqualTo("우유 영수증")
    }

    @Test fun utcIndependent() {
        val p = QueryParser({ ZoneOffset.UTC }) { LocalDate.of(2026, 12, 25) }.parse("오늘")
        assertThat(p.period!!.range.endMsExclusive - p.period!!.range.startMs).isEqualTo(86_400_000L)
    }

    @Test fun relativeRangeMatchesParse() {
        for ((word, preset) in listOf("지난달" to PeriodPreset.LAST_MONTH, "이번 주" to PeriodPreset.THIS_WEEK, "작년" to PeriodPreset.LAST_YEAR)) {
            assertThat(parser.rangeOf(preset)).isEqualTo(parser.parse(word).period!!.range)
        }
        assertThat(parser.rangeOf(PeriodPreset.MONTH)).isNull()
    }
}
