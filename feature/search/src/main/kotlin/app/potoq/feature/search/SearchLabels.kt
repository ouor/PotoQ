package app.potoq.feature.search

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.potoq.core.domain.SearchRepository
import app.potoq.core.model.DateRange
import app.potoq.core.model.PeriodPreset
import app.potoq.core.model.SearchQuery
import app.potoq.core.model.KindChip
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaSource
import app.potoq.core.model.SentFilter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 기간 프리셋: 조건 시트 목록이자 기간 칩 이름표. 범위는 도메인 파서가 계산한다(규칙이 한 곳에 있게). */
enum class PeriodWord(val word: String, val label: Int) {
    TODAY("오늘", R.string.period_today),
    THIS_WEEK("이번 주", R.string.period_this_week),
    THIS_MONTH("이번 달", R.string.period_this_month),
    LAST_MONTH("지난달", R.string.period_last_month),
    THIS_YEAR("올해", R.string.period_this_year),
    LAST_YEAR("작년", R.string.period_last_year),
    ;

    fun range(search: SearchRepository): DateRange? = search.parse(word).period?.range

    /** 상대 기간으로 저장할 수 있으면 그 프리셋(DOMAIN_API 7.4). */
    fun preset(search: SearchRepository): PeriodPreset? = search.parse(word).period?.preset?.takeIf { it in SearchQuery.RELATIVE }
}

/** 기간 칩 글자: 프리셋과 같으면 "지난달", 아니면 "11월 3일 ~ 11월 9일"/"11월"/"2025년". */
internal fun periodLabel(range: DateRange, search: SearchRepository, words: (PeriodWord) -> String): String {
    PeriodWord.entries.firstOrNull { it.range(search) == range }?.let { return words(it) }
    return rangeLabel(range)
}

/** 범위 그대로의 글자("11월", "2025년", "11월 3일 ~ 11월 9일"). */
internal fun rangeLabel(range: DateRange): String {
    val zone = ZoneId.systemDefault()
    val start = Instant.ofEpochMilli(range.startMs).atZone(zone).toLocalDate()
    val endIncl = Instant.ofEpochMilli(range.endMsExclusive - 1).atZone(zone).toLocalDate()
    val thisYear = LocalDate.now(zone).year
    fun md(d: LocalDate) = (if (d.year != thisYear) "${d.year}년 " else "") + "${d.monthValue}월 ${d.dayOfMonth}일"
    return when {
        start.dayOfYear == 1 && endIncl == start.withDayOfYear(start.lengthOfYear()) -> "${start.year}년"
        start.dayOfMonth == 1 && endIncl == start.withDayOfMonth(start.lengthOfMonth()) ->
            (if (start.year != thisYear) "${start.year}년 " else "") + "${start.monthValue}월"
        start == endIncl -> md(start)
        else -> "${md(start)} ~ ${md(endIncl)}"
    }
}

internal val KindChip.label: Int
    get() = when (this) {
        KindChip.PHOTO -> R.string.kind_photo
        KindChip.VIDEO -> R.string.kind_video
        KindChip.SCREENSHOT -> R.string.kind_screenshot
        KindChip.RECEIPT_DOCUMENT -> R.string.kind_receipt
        KindChip.SLIDE_NOTE -> R.string.kind_slide_note
        KindChip.CHAT_CAPTURE -> R.string.kind_chat_capture
        KindChip.SHOPPING_CAPTURE -> R.string.kind_shopping_capture
    }

internal val MediaSource.label: Int
    get() = when (this) {
        MediaSource.CAMERA -> R.string.source_camera
        MediaSource.KAKAO -> R.string.source_kakao
        MediaSource.SCREENSHOT -> R.string.source_screenshot
        MediaSource.DOWNLOAD -> R.string.source_download
        MediaSource.OTHER -> R.string.source_other
    }

internal val SentFilter.label: Int
    get() = when (this) {
        SentFilter.ANY -> R.string.sent_any
        SentFilter.NOT_SENT -> R.string.sent_not
        SentFilter.SENT -> R.string.sent_only
    }

/** 검색어 + 조건 요약 "우유 · 지난달 · 영수증·서류"(최근 검색 줄, 저장 시트). */
@Composable
internal fun describe(query: SearchQuery, search: SearchRepository, albumName: (MediaFilter) -> String? = { null }): String {
    val f = query.filter
    val words = PeriodWord.entries.associateWith { stringResource(it.label) }
    val parts = buildList {
        if (query.text.isNotBlank()) add(query.text.trim())
        f.period?.let { add(periodLabel(it, search) { w -> words.getValue(w) }) }
        f.kinds.sortedBy { it.ordinal }.forEach { add(stringResource(it.label)) }
        f.sources.sortedBy { it.ordinal }.forEach { add(stringResource(it.label)) }
        albumName(f)?.let { add(it) }
        if (f.sent != SentFilter.ANY) add(stringResource(f.sent.label))
    }
    return parts.joinToString(" · ")
}

/** 검색 기본 조건(보관 사진 포함). 이것과 다르면 "조건이 켜져 있다". */
internal val DefaultFilter = MediaFilter(includeArchived = true)

internal fun MediaFilter.hasConditions(): Boolean = this != DefaultFilter
