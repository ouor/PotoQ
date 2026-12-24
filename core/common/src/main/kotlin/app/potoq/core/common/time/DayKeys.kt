package app.potoq.core.common.time

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 날짜 키(ARCHITECTURE 4.1): 로컬 시간대 `yyyyMMdd` 정수(예: 20261225), 월 키 `yyyyMM`.
 * 동기화 때 계산해 저장하고, 시간대가 바뀌면 다시 계산한다.
 */
object DayKeys {
    fun of(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): Int =
        of(Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate())

    fun of(date: LocalDate): Int = date.year * 10_000 + date.monthValue * 100 + date.dayOfMonth

    fun toDate(dayKey: Int): LocalDate = LocalDate.of(dayKey / 10_000, dayKey / 100 % 100, dayKey % 100)

    fun monthKey(dayKey: Int): Int = dayKey / 100

    /** 그 날 0시(로컬)의 epoch ms. */
    fun startOfDayMs(dayKey: Int, zone: ZoneId = ZoneId.systemDefault()): Long =
        toDate(dayKey).atStartOfDay(zone).toInstant().toEpochMilli()
}
