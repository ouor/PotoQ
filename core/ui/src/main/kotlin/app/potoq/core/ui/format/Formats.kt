package app.potoq.core.ui.format

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * 숫자·날짜 형식(DESIGN_SYSTEM 9.3). 모든 화면이 이 함수만 쓴다(형식이 화면마다 갈라지지 않게).
 * 1차는 한국어만.
 */
object PotoqFormat {
    private val KO = Locale.KOREAN

    /** 장수: 1만 미만 "1,284장", 1만 이상 "4만 2천 장"(천 단위 반올림). */
    fun photos(count: Int): String = if (count < 10_000) "${number(count)}장" else "${tenThousands(count)} 장"

    /** 숫자만(앨범 타일): "1,284", 1만 이상 "4만 2천". */
    fun number(count: Int): String = if (count < 10_000) String.format(Locale.ROOT, "%,d", count) else tenThousands(count)

    private fun tenThousands(count: Int): String {
        val thousands = (count / 1000.0).roundToInt()
        val man = thousands / 10
        val cheon = thousands % 10
        return if (cheon == 0) "${man}만" else "${man}만 ${cheon}천"
    }

    /** 용량: 1GB 이상 "2.1GB", 미만 "380MB", 1MB 미만 "0.5MB", 0 이면 "0MB". */
    fun bytes(bytes: Long): String {
        val mb = bytes / 1_000_000.0
        return when {
            bytes >= 1_000_000_000L -> String.format(Locale.ROOT, "%.1fGB", bytes / 1_000_000_000.0)
            mb >= 1 -> "${mb.roundToLong()}MB"
            bytes <= 0L -> "0MB"
            else -> String.format(Locale.ROOT, "%.1fMB", mb.coerceAtLeast(0.1))
        }
    }

    /**
     * 보낸 데이터처럼 작은 양이 의미 있는 곳: "0바이트", "812바이트", "5.5KB", "48KB", 1MB 부터는 [bytes].
     * (1KB~1MB 를 [bytes] 로 쓰면 "0.1MB" 로 올라가 실제보다 크게 보인다.)
     */
    fun bytesExact(bytes: Long): String = when {
        bytes < 1_000 -> "${bytes.coerceAtLeast(0)}바이트"
        bytes < 10_000 -> String.format(Locale.ROOT, "%.1fKB", bytes / 1_000.0)
        bytes < 1_000_000 -> "${(bytes / 1_000.0).roundToLong()}KB"
        else -> bytes(bytes)
    }

    /** 받기 진행: "140 / 370MB". */
    fun bytesProgress(done: Long, total: Long): String = "${(done / 1_000_000.0).roundToLong()} / ${bytes(total)}"

    /** 남은 시간: "약 25분", "약 1시간 30분", 1분 미만 "곧 끝나요". */
    fun eta(ms: Long, nowMs: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
        val minutes = (ms / 60_000.0).roundToInt()
        return when {
            ms < 60_000 -> "곧 끝나요"
            minutes < 60 -> "약 ${minutes}분"
            else -> endsAround(nowMs + ms, nowMs, zone) // 한 시간이 넘으면 끝나는 시각(S2-26)
        }
    }

    /** 끝나는 시각, 30분 단위: "오후 11시쯤", "오후 11시 30분쯤", 다음 날 "내일 오전 2시쯤", 그 뒤 "12월 28일쯤". */
    fun endsAround(endMs: Long, nowMs: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
        val halfHour = 30 * 60_000L
        val end = zoned(((endMs + halfHour / 2) / halfHour) * halfHour, zone)
        val days = java.time.temporal.ChronoUnit.DAYS.between(zoned(nowMs, zone).toLocalDate(), end.toLocalDate())
        if (days >= 2) return "${end.monthValue}월 ${end.dayOfMonth}일쯤"
        val h = end.hour
        val clock = buildString {
            append(if (h < 12) "오전 " else "오후 ")
            append(if (h % 12 == 0) 12 else h % 12).append("시")
            if (end.minute != 0) append(" ").append(end.minute).append("분")
            append("쯤")
        }
        return if (days == 1L) "내일 $clock" else clock
    }

    /** 동영상 길이 "1:15", 한 시간 넘으면 "1:02:03". */
    fun duration(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /** TalkBack 용 동영상 길이 "동영상 1분 15초". */
    fun durationSpoken(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val m = total / 60
        val s = total % 60
        return buildString {
            append("동영상 ")
            if (m > 0) append("${m}분 ")
            append("${s}초")
        }.trim()
    }

    fun percent(fraction: Float): Int = (fraction * 100).toInt().coerceIn(0, 100)

    fun dayKeyToDate(dayKey: Int): LocalDate = LocalDate.of(dayKey / 10000, (dayKey / 100) % 100, dayKey % 100)

    /**
     * 날짜 머리글을 (첫 단어, 나머지) 로: 오늘/어제는 ("오늘", "12월 25일 금요일"),
     * 올해는 ("12월 22일 화요일", null), 지난해 이전 ("2025년 12월 25일", null).
     */
    fun dayHeader(dayKey: Int, today: LocalDate = LocalDate.now()): Pair<String, String?> {
        val date = dayKeyToDate(dayKey)
        val md = "${date.monthValue}월 ${date.dayOfMonth}일 ${weekday(date)}"
        return when {
            date == today -> "오늘" to md
            date == today.minusDays(1) -> "어제" to md
            date.year == today.year -> md to null
            else -> "${date.year}년 ${date.monthValue}월 ${date.dayOfMonth}일" to null
        }
    }

    /** 검색·앨범 묶음 머리글: ("11월 25일 수요일", "4장"). */
    fun dayHeaderWithCount(dayKey: Int, count: Int, today: LocalDate = LocalDate.now()): Pair<String, String> {
        val (lead, rest) = dayHeader(dayKey, today)
        return (if (rest != null) "$lead $rest" else lead) to photos(count)
    }

    /** 월 키(yyyyMM) → "2023년 9월". */
    fun month(monthKey: Int): String = "${monthKey / 100}년 ${monthKey % 100}월"

    private fun weekday(date: LocalDate) = date.dayOfWeek.getDisplayName(TextStyle.FULL, KO)

    private fun zoned(epochMs: Long, zone: ZoneId) = Instant.ofEpochMilli(epochMs).atZone(zone)

    /** "오후 3:12". */
    fun time(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val t = zoned(epochMs, zone)
        val ampm = if (t.hour < 12) "오전" else "오후"
        val h = (t.hour % 12).let { if (it == 0) 12 else it }
        return "$ampm $h:%02d".format(t.minute)
    }

    /** "오전 7:23:29": 연속 촬영을 가르는 초 단위 시각(고르기 뷰어 머리글, 2B-16). */
    fun timeSeconds(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val t = zoned(epochMs, zone)
        val ampm = if (t.hour < 12) "오전" else "오후"
        val h = (t.hour % 12).let { if (it == 0) 12 else it }
        return "$ampm $h:%02d:%02d".format(t.minute, t.second)
    }

    /** 뷰어 상단 날짜 "12월 24일" (지난해 이전이면 "2025년 12월 24일"). */
    fun date(epochMs: Long, zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone)): String {
        val d = zoned(epochMs, zone).toLocalDate()
        return if (d.year == today.year) "${d.monthValue}월 ${d.dayOfMonth}일" else "${d.year}년 ${d.monthValue}월 ${d.dayOfMonth}일"
    }

    /** 뷰어 제목 "2023. 4. 16."(S2-23): 200% 글자에서도 한 줄. 시각은 정보 패널에. */
    fun dateShort(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val d = zoned(epochMs, zone).toLocalDate()
        return "${d.year}. ${d.monthValue}. ${d.dayOfMonth}."
    }

    /** 정보 패널 "12월 24일 목요일 오후 3:12". */
    fun dateTimeLong(epochMs: Long, zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone)): String {
        val d = zoned(epochMs, zone).toLocalDate()
        val y = if (d.year == today.year) "" else "${d.year}년 "
        return "$y${d.monthValue}월 ${d.dayOfMonth}일 ${weekday(d)} ${time(epochMs, zone)}"
    }

    /** TalkBack 사진 칸: "12월 24일 오후 3시 12분 사진". */
    fun photoSpoken(epochMs: Long, video: Boolean, zone: ZoneId = ZoneId.systemDefault()): String {
        val t = zoned(epochMs, zone)
        val ampm = if (t.hour < 12) "오전" else "오후"
        val h = (t.hour % 12).let { if (it == 0) 12 else it }
        return "${t.monthValue}월 ${t.dayOfMonth}일 $ampm ${h}시 ${t.minute}분 ${if (video) "동영상" else "사진"}"
    }

    /** "1280×960". */
    fun resolution(width: Int, height: Int): String = "$width×$height"

    /** 카메라 이름: 모델에 제조사가 이미 들어 있으면 모델만("Pixel 8" / "samsung SM-S918N" → 그대로). 둘 다 없으면 null. */
    fun camera(make: String?, model: String?): String? {
        val mk = make?.trim().orEmpty()
        val md = model?.trim().orEmpty()
        return when {
            md.isEmpty() -> mk.ifEmpty { null }
            mk.isEmpty() || md.startsWith(mk, ignoreCase = true) -> md
            else -> "$mk $md"
        }
    }

    /**
     * 촬영 값 한 줄: "ƒ/1.7 · 1/250 · 24mm · ISO 50". 없는 값은 빠진다. 다 없으면 null.
     * 초점 거리는 35mm 환산이 있으면 그것(사람이 아는 숫자), 없으면 실제 값.
     */
    fun exposure(fNumber: Float?, exposureTimeS: Double?, focalLengthMm: Float?, focalLength35mm: Int?, iso: Int?): String? =
        listOfNotNull(
            fNumber?.takeIf { it > 0f }?.let { "ƒ/${trimDecimal(it.toDouble())}" },
            exposureTimeS?.takeIf { it > 0.0 }?.let { shutter(it) },
            focalLength35mm?.takeIf { it > 0 }?.let { "${it}mm" } ?: focalLengthMm?.takeIf { it > 0f }?.let { "${trimDecimal(it.toDouble())}mm" },
            iso?.takeIf { it > 0 }?.let { "ISO $it" },
        ).joinToString(" · ").ifEmpty { null }

    /**
     * 비교·고르기 칸의 촬영 정보(2B-15·16): 셔터, 조리개, ISO 순서의 조각. 칸이 좁으면 조각 사이에서만 줄을 바꾼다.
     * 예: ["1/250", "ƒ/2.8", "ISO 400"]. 없는 값은 빠진다.
     */
    fun shot(exposureTimeS: Double?, fNumber: Float?, iso: Int?): List<String> = listOfNotNull(
        exposureTimeS?.takeIf { it > 0.0 }?.let { shutter(it) },
        fNumber?.takeIf { it > 0f }?.let { "ƒ/${trimDecimal(it.toDouble())}" },
        iso?.takeIf { it > 0 }?.let { "ISO $it" },
    )

    /** 셔터: 1초 미만 "1/250", 1초 이상 "2초", "1.5초". */
    fun shutter(seconds: Double): String =
        if (seconds >= 1.0) "${trimDecimal(seconds)}초" else "1/${(1.0 / seconds).roundToLong()}"

    /** 좌표: "37.56650, 126.97800"(소수 다섯 자리, 약 1m). */
    fun coordinates(latitude: Double, longitude: Double): String =
        String.format(Locale.ROOT, "%.5f, %.5f", latitude, longitude)

    /** 1.8 → "1.8", 2.0 → "2", 6.3 → "6.3"(소수 한 자리까지). */
    private fun trimDecimal(v: Double): String {
        val r = (v * 10).roundToLong()
        return if (r % 10 == 0L) "${r / 10}" else String.format(Locale.ROOT, "%.1f", r / 10.0)
    }
}
