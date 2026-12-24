package app.potoq.core.common.time

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class DayKeysTest {
    private val seoul = ZoneId.of("Asia/Seoul")

    @Test
    fun dayKeyUsesLocalZone() {
        // 2026-12-24T15:30Z = 서울 2026-12-25 00:30
        val epoch = java.time.Instant.parse("2026-12-24T15:30:00Z").toEpochMilli()
        assertEquals(20261225, DayKeys.of(epoch, seoul))
        assertEquals(20261224, DayKeys.of(epoch, ZoneId.of("UTC")))
    }

    @Test
    fun roundTrip() {
        val date = LocalDate.of(2024, 1, 7)
        assertEquals(date, DayKeys.toDate(DayKeys.of(date)))
        assertEquals(202401, DayKeys.monthKey(20240107))
    }
}
