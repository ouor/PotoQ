package app.potoq.core.ui.format

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate

class PotoqFormatTest {
    @Test fun photos() {
        assertThat(PotoqFormat.photos(1284)).isEqualTo("1,284장")
        assertThat(PotoqFormat.photos(42_000)).isEqualTo("4만 2천 장")
        assertThat(PotoqFormat.photos(26_040)).isEqualTo("2만 6천 장")
        assertThat(PotoqFormat.photos(40_000)).isEqualTo("4만 장")
        assertThat(PotoqFormat.number(2104)).isEqualTo("2,104")
    }

    @Test fun bytes() {
        assertThat(PotoqFormat.bytes(2_100_000_000)).isEqualTo("2.1GB")
        assertThat(PotoqFormat.bytes(380_000_000)).isEqualTo("380MB")
        assertThat(PotoqFormat.bytes(500_000)).isEqualTo("0.5MB")
        assertThat(PotoqFormat.bytesExact(0)).isEqualTo("0바이트")
        assertThat(PotoqFormat.bytesExact(812)).isEqualTo("812바이트")
        assertThat(PotoqFormat.bytesExact(5_512)).isEqualTo("5.5KB")
        assertThat(PotoqFormat.bytesExact(48_300)).isEqualTo("48KB")
        assertThat(PotoqFormat.bytesExact(2_400_000)).isEqualTo("2MB")
        assertThat(PotoqFormat.bytesProgress(140_000_000, 370_000_000)).isEqualTo("140 / 370MB")
    }

    @Test fun dateShort() {
        val zone = java.time.ZoneId.of("Asia/Seoul")
        val t = java.time.ZonedDateTime.of(2023, 4, 16, 23, 59, 0, 0, zone).toInstant().toEpochMilli()
        assertThat(PotoqFormat.dateShort(t, zone)).isEqualTo("2023. 4. 16.")
    }

    @Test fun eta() {
        assertThat(PotoqFormat.eta(25 * 60_000L)).isEqualTo("약 25분")
        // 한 시간이 넘으면 끝나는 시각: 12월 26일 21:40 기준.
        val zone = java.time.ZoneId.of("Asia/Seoul")
        val now = java.time.ZonedDateTime.of(2026, 12, 26, 21, 40, 0, 0, zone).toInstant().toEpochMilli()
        assertThat(PotoqFormat.eta(80 * 60_000L, now, zone)).isEqualTo("오후 11시쯤")
        assertThat(PotoqFormat.eta(110 * 60_000L, now, zone)).isEqualTo("오후 11시 30분쯤")
        assertThat(PotoqFormat.eta(5 * 3_600_000L, now, zone)).isEqualTo("내일 오전 2시 30분쯤")
        assertThat(PotoqFormat.eta(50 * 3_600_000L, now, zone)).isEqualTo("12월 28일쯤")
        assertThat(PotoqFormat.eta(30_000)).isEqualTo("곧 끝나요")
    }

    @Test fun duration() {
        assertThat(PotoqFormat.duration(75_000)).isEqualTo("1:15")
        assertThat(PotoqFormat.duration(3_723_000)).isEqualTo("1:02:03")
    }

    @Test fun dayHeader() {
        val today = LocalDate.of(2026, 12, 25)
        assertThat(PotoqFormat.dayHeader(20261225, today)).isEqualTo("오늘" to "12월 25일 금요일")
        assertThat(PotoqFormat.dayHeader(20261224, today)).isEqualTo("어제" to "12월 24일 목요일")
        assertThat(PotoqFormat.dayHeader(20261222, today)).isEqualTo("12월 22일 화요일" to null)
        assertThat(PotoqFormat.dayHeader(20251225, today)).isEqualTo("2025년 12월 25일" to null)
        assertThat(PotoqFormat.month(202309)).isEqualTo("2023년 9월")
    }

    @Test fun cameraAndExposure() {
        assertThat(PotoqFormat.camera("samsung", "SM-S918N")).isEqualTo("samsung SM-S918N")
        assertThat(PotoqFormat.camera("Google", "Google Pixel 8")).isEqualTo("Google Pixel 8")
        assertThat(PotoqFormat.camera(null, " ")).isNull()
        assertThat(PotoqFormat.exposure(1.7f, 0.004, 6.3f, 24, 50)).isEqualTo("ƒ/1.7 · 1/250 · 24mm · ISO 50")
        assertThat(PotoqFormat.exposure(2.0f, null, 6.3f, null, null)).isEqualTo("ƒ/2 · 6.3mm")
        assertThat(PotoqFormat.exposure(null, null, null, null, null)).isNull()
        assertThat(PotoqFormat.shutter(2.0)).isEqualTo("2초")
        assertThat(PotoqFormat.shutter(1.0 / 60)).isEqualTo("1/60")
        assertThat(PotoqFormat.coordinates(37.5665, 126.978)).isEqualTo("37.56650, 126.97800")
    }

    @Test fun timeSecondsAndShotForPickHeader() {
        val zone = java.time.ZoneId.of("Asia/Seoul")
        val t = java.time.ZonedDateTime.of(2026, 12, 25, 7, 23, 29, 0, zone).toInstant().toEpochMilli()
        assertThat(PotoqFormat.timeSeconds(t, zone)).isEqualTo("오전 7:23:29")
        assertThat(PotoqFormat.timeSeconds(t + 12 * 3_600_000L, zone)).isEqualTo("오후 7:23:29")
        assertThat(PotoqFormat.shot(1.0 / 250, 2.8f, 400).joinToString(" ")).isEqualTo("1/250 ƒ/2.8 ISO 400")
    }
}
