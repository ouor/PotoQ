package app.potoq.core.index.query

import app.potoq.core.model.DateRange
import app.potoq.core.model.ParsedQuery
import app.potoq.core.model.PeriodPreset
import app.potoq.core.model.RecognizedPeriod
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * 한국어 기간 표현 → 조건 칩(S-06, ARCHITECTURE 2.5 1단계). 규칙 기반, 순수 Kotlin(PC에서도 같은 결과).
 *
 * 인식: 오늘·어제·그제·이번 주·지난주·이번 달·지난달·올해·작년·재작년, "3월"·"작년 3월"·"2023년 3월", "2023년",
 * 계절("여름", "작년 겨울"). 하나만 인식한다(가장 앞의 것). 바로 붙은 조사(에·에서·의·때·쯤)는 기간에 포함해 지운다.
 *
 * 규칙: 주는 월요일 시작. "3월"만 쓰면 가장 최근의 3월(이번 달 포함). 계절은 봄 3~5월, 여름 6~8월, 가을 9~11월,
 * 겨울 = 그해 12월~다음 해 2월. 연도 없는 계절은 시작이 오늘 이전인 가장 최근 계절.
 */
class QueryParser(private val zone: () -> ZoneId = { ZoneId.systemDefault() }, private val today: () -> LocalDate) {

    fun parse(text: String): ParsedQuery {
        val m = PATTERN.find(text) ?: return ParsedQuery(text, text.trim(), null)
        val period = resolve(m, today()) ?: return ParsedQuery(text, text.trim(), null)
        val (start, endEx) = period.second
        val z = zone()
        val range = DateRange(start.atStartOfDay(z).toInstant().toEpochMilli(), endEx.atStartOfDay(z).toInstant().toEpochMilli())
        val rest = (text.substring(0, m.range.first) + " " + text.substring(m.range.last + 1))
            .replace(SPACES, " ").trim()
        return ParsedQuery(text, rest, RecognizedPeriod(period.first, range, m.range.first, m.range.last + 1))
    }

    /**
     * 상대 기간(DOMAIN_API 7.4 `SearchQuery.relativePeriod`)을 지금 시각·시간대로 범위로 바꾼다.
     * 검색과 자동 앨범 갱신(코어 B)이 같은 함수를 쓴다. MONTH·YEAR·SEASON 은 고정 범위라 null.
     */
    fun rangeOf(preset: PeriodPreset): DateRange? {
        val t = today()
        val (s, e) = when (preset) {
            PeriodPreset.TODAY -> t to t.plusDays(1)
            PeriodPreset.YESTERDAY -> t.minusDays(1) to t
            PeriodPreset.THIS_WEEK -> monday(t) to monday(t).plusWeeks(1)
            PeriodPreset.LAST_WEEK -> monday(t).minusWeeks(1) to monday(t)
            PeriodPreset.THIS_MONTH -> t.withDayOfMonth(1) to t.withDayOfMonth(1).plusMonths(1)
            PeriodPreset.LAST_MONTH -> t.withDayOfMonth(1).minusMonths(1) to t.withDayOfMonth(1)
            PeriodPreset.THIS_YEAR -> LocalDate.of(t.year, 1, 1) to LocalDate.of(t.year + 1, 1, 1)
            PeriodPreset.LAST_YEAR -> LocalDate.of(t.year - 1, 1, 1) to LocalDate.of(t.year, 1, 1)
            PeriodPreset.YEAR_BEFORE_LAST -> LocalDate.of(t.year - 2, 1, 1) to LocalDate.of(t.year - 1, 1, 1)
            PeriodPreset.MONTH, PeriodPreset.YEAR, PeriodPreset.SEASON -> return null
        }
        val z = zone()
        return DateRange(s.atStartOfDay(z).toInstant().toEpochMilli(), e.atStartOfDay(z).toInstant().toEpochMilli())
    }

    private fun resolve(m: MatchResult, t: LocalDate): Pair<PeriodPreset, Pair<LocalDate, LocalDate>>? {
        val g = m.groups
        g["rel"]?.value?.let { rel ->
            val r = rel.replace(" ", "")
            return when (r) {
                "오늘" -> PeriodPreset.TODAY to (t to t.plusDays(1))
                "어제" -> PeriodPreset.YESTERDAY to (t.minusDays(1) to t)
                "그제", "그저께" -> PeriodPreset.YESTERDAY to (t.minusDays(2) to t.minusDays(1))
                "이번주", "금주" -> PeriodPreset.THIS_WEEK to (monday(t) to monday(t).plusWeeks(1))
                "지난주", "저번주" -> PeriodPreset.LAST_WEEK to (monday(t).minusWeeks(1) to monday(t))
                "이번달" -> PeriodPreset.THIS_MONTH to (t.withDayOfMonth(1) to t.withDayOfMonth(1).plusMonths(1))
                "지난달", "저번달" -> PeriodPreset.LAST_MONTH to (t.withDayOfMonth(1).minusMonths(1) to t.withDayOfMonth(1))
                else -> null
            }
        }
        val ryear = g["ryear"]?.value ?: g["ryear2"]?.value
        val year: Int? = (g["year"]?.value ?: g["year2"]?.value)?.toInt() ?: ryear?.let { relYear(it, t) }
        val yearPreset = ryear?.let { relYearPreset(it) }
        g["month"]?.value?.toInt()?.let { mo ->
            if (mo !in 1..12) return null
            val y = year ?: if (mo <= t.monthValue) t.year else t.year - 1
            val s = LocalDate.of(y, mo, 1)
            return PeriodPreset.MONTH to (s to s.plusMonths(1))
        }
        g["season"]?.value?.let { name ->
            val startMonth = SEASONS.getValue(name)
            val y = year ?: run {
                val thisYear = LocalDate.of(t.year, startMonth, 1)
                if (!thisYear.isAfter(t)) t.year else t.year - 1
            }
            val s = LocalDate.of(y, startMonth, 1)
            return PeriodPreset.SEASON to (s to s.plusMonths(3))
        }
        if (year != null) {
            val s = LocalDate.of(year, 1, 1)
            return (yearPreset ?: PeriodPreset.YEAR) to (s to s.plusYears(1))
        }
        return null
    }

    private fun monday(t: LocalDate) = t.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    private fun relYear(word: String, t: LocalDate): Int = when (word) {
        "올해", "금년", "이번해" -> t.year
        "작년", "지난해", "작년도" -> t.year - 1
        else -> t.year - 2 // 재작년
    }

    private fun relYearPreset(word: String): PeriodPreset = when (word) {
        "올해", "금년", "이번해" -> PeriodPreset.THIS_YEAR
        "작년", "지난해", "작년도" -> PeriodPreset.LAST_YEAR
        else -> PeriodPreset.YEAR_BEFORE_LAST
    }

    companion object {
        private val SEASONS = mapOf("봄" to 3, "여름" to 6, "가을" to 9, "겨울" to 12)
        private val SPACES = Regex("\\s+")
        private const val PARTICLE = "(?:에서|에|의|때|쯤|즈음)?"

        // 앞뒤가 다른 한글 낱말의 일부가 아닐 때만(예: "봄동"·"여름옷"은 그대로 둔다 — 계절 뒤에는 조사만 허용).
        private val PATTERN = Regex(
            "(?<![가-힣0-9])(?:" +
                "(?<rel>오늘|어제|그저께|그제|이번 ?주|금주|지난 ?주|저번 ?주|이번 ?달|지난 ?달|저번 ?달)" +
                "|(?:(?<year>(?:19|20)\\d{2}) ?년|(?<ryear>재작년|작년도|작년|지난해|올해|금년))?" +
                " ?(?:(?<month>1[0-2]|0?[1-9]) ?월|(?<season>봄|여름|가을|겨울))" +
                "|(?<year2>(?:19|20)\\d{2}) ?년|(?<ryear2>재작년|작년|지난해|올해|금년)" +
                ")$PARTICLE(?![가-힣])",
        )
    }
}
