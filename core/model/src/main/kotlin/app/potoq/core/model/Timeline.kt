package app.potoq.core.model

/**
 * 타임라인 그리드의 한 칸. 머리글도 칸 하나를 차지한다(`GridItemSpan(maxLineSpan)`).
 * 그리드 키: 머리글 `h_<dayKey>`, 사진 media id (ARCHITECTURE 2.9).
 */
sealed interface TimelineRow {
    data class DayHeader(val dayKey: Int, val count: Int) : TimelineRow
    data class Cell(val item: MediaItem) : TimelineRow
}

/** 빠른 스크롤바 월 구간(L-03). [firstIndex] 는 그 달 첫 머리글의 절대 그리드 인덱스. */
data class MonthAnchor(val monthKey: Int, val firstIndex: Int, val count: Int)

/**
 * 날짜별 개수로 만든 타임라인 위치 표(ARCHITECTURE 2.9 r2). 그리드의 절대 인덱스를 DB 집계가 정한다.
 *
 * - `days[d]` = 날짜 키(내림차순), `counts[d]` = 그 날 사진 수,
 *   `firstIndex[d]` = 그 날 머리글의 절대 인덱스 = 앞선 날들의 (개수 + 1) 합.
 * - [totalItems] = 사진 수 + 날짜 수 = `PagingData<TimelineRow>` 의 전체 칸 수(자리 표시자 포함).
 *
 * 배열을 공개하지만 바꾸면 안 된다(만든 쪽이 소유). 4만 장 기준 날짜 약 1,500개.
 */
class TimelineLayout private constructor(
    val days: IntArray,
    val counts: IntArray,
    val firstIndex: IntArray,
) {
    val dayCount: Int get() = days.size
    val mediaCount: Int = counts.sum()
    val totalItems: Int = mediaCount + days.size
    val isEmpty: Boolean get() = days.isEmpty()

    /** 월 앵커(내림차순). 빠른 스크롤바 말풍선 "2023년 9월" 용. */
    val months: List<MonthAnchor> by lazy {
        buildList {
            var d = 0
            while (d < days.size) {
                val month = days[d] / 100
                val start = d
                var count = 0
                while (d < days.size && days[d] / 100 == month) count += counts[d++]
                add(MonthAnchor(month, firstIndex[start], count))
            }
        }
    }

    /** [index] 칸이 속한 날짜의 위치(0..dayCount-1). 이분 탐색, O(log n). */
    fun dayPositionAt(index: Int): Int {
        require(index in 0 until totalItems) { "index $index out of 0 until $totalItems" }
        var lo = 0
        var hi = days.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (firstIndex[mid] <= index) lo = mid else hi = mid - 1
        }
        return lo
    }

    fun isHeader(index: Int): Boolean = firstIndex[dayPositionAt(index)] == index

    /** 날짜 키의 머리글 인덱스, 없으면 null. */
    fun headerIndexOf(dayKey: Int): Int? {
        val pos = days.indexOfFirst { it == dayKey }
        return if (pos < 0) null else firstIndex[pos]
    }

    override fun equals(other: Any?): Boolean =
        other is TimelineLayout && days.contentEquals(other.days) && counts.contentEquals(other.counts)

    override fun hashCode(): Int = 31 * days.contentHashCode() + counts.contentHashCode()

    override fun toString(): String = "TimelineLayout(days=${days.size}, media=$mediaCount)"

    companion object {
        val EMPTY = of(IntArray(0), IntArray(0))

        /** [days] 는 내림차순, [counts] 는 같은 길이·양수. */
        fun of(days: IntArray, counts: IntArray): TimelineLayout {
            require(days.size == counts.size) { "days/counts size mismatch" }
            val first = IntArray(days.size)
            var acc = 0
            for (d in days.indices) {
                require(counts[d] > 0) { "count must be > 0" }
                if (d > 0) require(days[d] < days[d - 1]) { "days must be strictly descending" }
                first[d] = acc
                acc += counts[d] + 1
            }
            return TimelineLayout(days.copyOf(), counts.copyOf(), first)
        }
    }
}
