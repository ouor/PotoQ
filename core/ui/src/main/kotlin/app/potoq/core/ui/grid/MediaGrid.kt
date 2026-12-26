package app.potoq.core.ui.grid

import app.potoq.core.ui.format.isRaw
import app.potoq.core.designsystem.PotoqTheme
import androidx.compose.runtime.mutableLongStateOf
import android.os.SystemClock
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toIntRect
import androidx.paging.compose.LazyPagingItems
import app.potoq.core.designsystem.component.DateHeader
import app.potoq.core.designsystem.component.DaySelectState
import app.potoq.core.designsystem.component.MonthHeader
import app.potoq.core.designsystem.component.PhotoCellFrame
import app.potoq.core.designsystem.component.PhotoCellState
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaKind
import app.potoq.core.model.TimelineLayout
import app.potoq.core.model.TimelineRow
import app.potoq.core.ui.common.rememberToday
import app.potoq.core.ui.common.ViewerOpenTrace
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.image.MediaImages
import app.potoq.core.ui.image.MediaThumbnail
import app.potoq.core.ui.motion.ContainerKey
import app.potoq.core.ui.motion.containerSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDate

/** 칸 위에 보일 표지. 사진 탭은 둘 다 끔(사진 위에는 아무것도 얹지 않는다). */
@Immutable
data class CellBadges(val favorite: Boolean = false, val sent: Boolean = false)

/**
 * 날짜 머리글 + 사진 칸 그리드(10.2 PhotoGrid). 사진 탭·앨범 상세·검색 결과가 같이 쓴다.
 *
 * - 위치 기반 Paging(ADR-0009 r2): [layout] 이 머리글 위치를 정하고 [rows] 가 칸을 채운다.
 *   안정 키(머리글 `h_<dayKey>`, 사진 id), contentType("header"/"cell"), 썸네일 크기 버킷 지정.
 * - 핀치: [onStepChange] 가 있으면 두 손가락으로 [GridStep] 을 바꾼다(손가락 아래 칸 기준 위치 유지).
 * - 길게 눌러 선택 시작 + 끌어서 연속 선택(지나간 범위), 화면 끝에서 자동 스크롤.
 * - 선택 모드에서 날짜 머리글 원 → [onToggleDay].
 * - 오른쪽 빠른 스크롤 + 월 말풍선.
 *
 * @param topContent 그리드 맨 위 한 칸(진행 배너·권한 카드). 함께 스크롤된다.
 * @param bottomContent 그리드 맨 아래 한 칸(앨범 "추천" 등). 끌어 고르기 대상이 아니다.
 */
@Composable
fun MediaGrid(
    rows: LazyPagingItems<TimelineRow>,
    layout: TimelineLayout,
    step: GridStep,
    selection: MediaSelection,
    selectionMode: Boolean,
    onOpen: (item: MediaItem, index: Int) -> Unit,
    onSelectionChange: (MediaSelection) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    onStepChange: ((GridStep) -> Unit)? = null,
    onToggleDay: (dayKey: Int) -> Unit = {},
    badges: CellBadges = CellBadges(),
    showDayCount: Boolean = false,
    /** 달 머리글만(S2-22): 앨범·보관함처럼 하루 한두 장인 목록에서 날짜 머리글이 줄을 통째로 쓰지 않게. */
    monthHeaders: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(bottom = 96.dp),
    topContent: (@Composable () -> Unit)? = null,
    bottomContent: (@Composable () -> Unit)? = null,
) {
    val lead = if (topContent != null) 1 else 0
    // pointerInput(Unit) 안에서 읽는 값은 최신으로(배너가 뒤늦게 붙으면 lead 가 바뀐다).
    val currentLead by rememberUpdatedState(lead)
    val currentOnSelectionChange by rememberUpdatedState(onSelectionChange)
    val currentOnStepChange by rememberUpdatedState(onStepChange)
    val rowTotal = minOf(rows.itemCount, layout.totalItems)
    val today by rememberToday()
    val monthFirstDays = remember(layout) { layout.months.map { layout.days[layout.dayPositionAt(it.firstIndex)] }.toSet() }
    // 달 머리글 단계(월별·6열, 또는 [monthHeaders]): 달 안의 날짜 머리글은 그리드에서 뺀다
    // (줄 전체를 차지해 줄이 날마다 끊기지 않게, B-m21·S2-22). 사진 탭 3·4열은 날짜 머리글 그대로.
    fun foldsMonths(s: GridStep) = monthHeaders || s.monthly || s.columns >= 6
    val folded = remember(layout) { MonthFold(layout) }
    val currentFolded by rememberUpdatedState(foldsMonths(step))
    fun rowOf(g: Int) = if (currentFolded) folded.rowOf(g) else g
    val total = if (foldsMonths(step)) folded.gridCount(rowTotal) else rowTotal
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val currentSelection by rememberUpdatedState(selection)
    val currentSelectionMode by rememberUpdatedState(selectionMode)
    val currentStep by rememberUpdatedState(step)

    // 끌어 선택 상태
    var dragStart by remember { mutableStateOf<Int?>(null) }
    var dragBase by remember { mutableStateOf(MediaSelection.EMPTY) }
    var dragSelecting by remember { mutableStateOf(true) }
    var autoScroll by remember { mutableFloatStateOf(0f) }
    // 길게 누른 손가락을 떼면 칸의 clickable 도 클릭을 받는다 → 방금 고른 칸이 다시 풀리지 않게 잠깐 무시.
    var longPressEndedAt by remember { mutableLongStateOf(0L) }
    val currentOnOpen by rememberUpdatedState(onOpen)
    // 한 번 만든 클릭 처리기를 모든 칸이 같이 쓴다(칸이 건너뛰어지려면 인자가 그대로여야 한다).
    val onCellClick: (MediaItem, Int) -> Unit = remember {
        { item, index ->
            if (dragStart == null && SystemClock.uptimeMillis() - longPressEndedAt >= 300) {
                if (currentSelectionMode) currentOnSelectionChange(currentSelection.toggle(item)) else { ViewerOpenTrace.begin(); currentOnOpen(item, index) }
            }
        }
    }

    fun itemAt(index: Int): MediaItem? = rowOf(index).takeIf { it < rows.itemCount }?.let { (rows.peek(it) as? TimelineRow.Cell)?.item }

    fun applyRange(from: Int, to: Int) {
        val range = if (from <= to) from..to else to..from
        val items = range.mapNotNull { itemAt(it) }
        currentOnSelectionChange(if (dragSelecting) dragBase.plus(items) else dragBase.minus(items.map { it.ref }))
    }

    fun indexAt(offset: Offset): Int? = state.layoutInfo.visibleItemsInfo.firstOrNull {
        it.contentType == CELL && it.size.toIntRect().translate(it.offset).contains(androidx.compose.ui.unit.IntOffset(offset.x.toInt(), offset.y.toInt()))
    }?.index?.minus(currentLead)

    LaunchedEffect(autoScroll) {
        if (autoScroll == 0f) return@LaunchedEffect
        while (isActive) {
            state.scrollBy(autoScroll)
            delay(16)
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val cellPx = with(density) { (maxWidth / step.columns).roundToPx() }
        val bucket = if (cellPx > 300) MediaImages.LARGE else MediaImages.SMALL
        val viewportHeight = with(density) { maxHeight.toPx() }
        val edge = with(density) { 64.dp.toPx() }

        LazyVerticalGrid(
            columns = GridCells.Fixed(step.columns),
            state = state,
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(step.gap.dp),
            verticalArrangement = Arrangement.spacedBy(step.gap.dp),
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (onStepChange == null) {
                        Modifier
                    } else {
                        Modifier.pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                var zoom = 1f
                                do {
                                    val event = awaitPointerEvent()
                                    if (event.changes.count { it.pressed } >= 2) {
                                        zoom *= event.calculateZoom()
                                        val centroid = event.calculateCentroid()
                                        val next = when {
                                            zoom > 1.35f -> currentStep.zoomIn()
                                            zoom < 0.74f -> currentStep.zoomOut()
                                            else -> null
                                        }
                                        if (next != null && next != currentStep) {
                                            // 기준 칸을 행 번호로 바꿔 두고, 새 단계의 그리드 번호로 다시 바꾼다(월별 ↔ 일별은 번호가 다르다).
                                            val anchorRow = (indexAt(centroid) ?: (state.firstVisibleItemIndex - currentLead).coerceAtLeast(0)).let(::rowOf)
                                            val anchor = (if (foldsMonths(next)) folded.gridOf(anchorRow) else anchorRow) + currentLead
                                            currentOnStepChange?.invoke(next)
                                            scope.launch { state.scrollToItem(anchor) }
                                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                            zoom = 1f
                                        }
                                        event.changes.forEach { it.consume() }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        }
                    },
                )
                .pointerInput(Unit) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { offset ->
                            val index = indexAt(offset) ?: return@detectDragGesturesAfterLongPress
                            val item = itemAt(index) ?: return@detectDragGesturesAfterLongPress
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            dragStart = index
                            dragBase = currentSelection
                            dragSelecting = !(currentSelectionMode && item.ref in currentSelection)
                            applyRange(index, index)
                        },
                        onDragEnd = { dragStart = null; autoScroll = 0f; longPressEndedAt = SystemClock.uptimeMillis() },
                        onDragCancel = { dragStart = null; autoScroll = 0f; longPressEndedAt = SystemClock.uptimeMillis() },
                        onDrag = { change, _ ->
                            val start = dragStart ?: return@detectDragGesturesAfterLongPress
                            val y = change.position.y
                            autoScroll = when {
                                y > viewportHeight - edge -> 18f
                                y < edge -> -18f
                                else -> 0f
                            }
                            indexAt(change.position)?.let { applyRange(start, it) }
                        },
                    )
                },
        ) {
            if (topContent != null) {
                item(key = "top", span = { GridItemSpan(maxLineSpan) }, contentType = "top") { topContent() }
            }
            items(
                count = total,
                key = { g -> gridKey(rows, layout, rowOf(g)) },
                span = { g -> val index = rowOf(g); if (index < layout.totalItems && layout.isHeader(index)) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
                contentType = { g -> val index = rowOf(g); if (index < layout.totalItems && layout.isHeader(index)) HEADER else CELL },
            ) { g ->
                val index = rowOf(g)
                when (val row = if (index < rows.itemCount) rows[index] else null) {
                    is TimelineRow.DayHeader -> Header(row, foldsMonths(step), selection, selectionMode, showDayCount, today, monthFirstDays, onToggleDay)
                    // 칸은 따로 된 컴포저블(S2-20): 페이지가 붙거나 빠질 때마다 rows 가 바뀌어 이 람다는 다시 돌지만,
                    // 같은 사진·같은 선택이면 GridCell 은 건너뛴다(보이는 칸 전부를 다시 만들던 것이 플링 중 느린 프레임의 1/3).
                    is TimelineRow.Cell -> GridCell(row.item, index, selectionMode, row.item.ref in selection, badges, bucket, onCellClick)
                    null -> if (index < layout.totalItems && layout.isHeader(index)) Spacer(Modifier.fillMaxWidth().height(48.dp)) else Box(Modifier.aspectRatio(1f))
                }
            }
            if (bottomContent != null) {
                item(key = "bottom", span = { GridItemSpan(maxLineSpan) }, contentType = "bottom") { bottomContent() }
            }
        }
        if (!step.monthly || total > 0) {
            FastScroller(
                state = state,
                totalItems = total + lead,
                labelAt = { i ->
                    val idx = rowOf((i - lead).coerceIn(0, (total - 1).coerceAtLeast(0))).coerceIn(0, (layout.totalItems - 1).coerceAtLeast(0))
                    if (layout.totalItems == 0) null else PotoqFormat.month(layout.days[layout.dayPositionAt(idx)] / 100)
                },
                modifier = Modifier.align(Alignment.TopEnd),
            )
        }
    }
}

@Composable
private fun GridCell(
    item: MediaItem,
    index: Int,
    selectionMode: Boolean,
    selected: Boolean,
    badges: CellBadges,
    bucket: Int,
    onClick: (MediaItem, Int) -> Unit,
) {
    PhotoCellFrame(
        state = PhotoCellState(
            selectionMode = selectionMode,
            selected = selected,
            durationText = item.durationMs?.let(PotoqFormat::duration),
            motion = item.motion != app.potoq.core.model.MotionKind.NONE,
            favorite = badges.favorite && item.isFavorite,
            sent = badges.sent && item.isSent,
            raw = item.isRaw,
        ),
        placeholder = false,
        modifier = Modifier
            // 뷰어를 열고 닫을 때 이 칸이 짝이면 컨테이너 변형(짝이 아닌 칸은 아무것도 달지 않는다).
            .containerSource(remember(item.ref) { ContainerKey.Media(item.ref) })
            // 설명 문자열은 접근성 서비스가 물을 때만 만든다(칸마다 날짜 서식을 돌리지 않게).
            .semantics(mergeDescendants = true) {
                contentDescription = cellDescription(item)
                this.selected = selected
            }
            .clickable { onClick(item, index) },
    ) {
        MediaThumbnail(item.ref, sizePx = bucket, placeholder = PotoqTheme.colors.photoPlaceholder)
    }
}

@Composable
private fun Header(
    row: TimelineRow.DayHeader,
    monthOnly: Boolean,
    selection: MediaSelection,
    selectionMode: Boolean,
    showDayCount: Boolean,
    today: LocalDate,
    monthFirstDays: Set<Int>,
    onToggleDay: (Int) -> Unit,
) {
    if (monthOnly) {
        // 달 머리글 단계: 그 달 첫 날짜 머리글만 "2023년 9월"(달 안 머리글은 그리드에 없다).
        if (row.dayKey in monthFirstDays) MonthHeader(PotoqFormat.month(row.dayKey / 100)) else Spacer(Modifier.height(0.dp))
        return
    }
    val (lead, rest) = remember(row.dayKey, showDayCount, today) {
        if (showDayCount) PotoqFormat.dayHeaderWithCount(row.dayKey, row.count, today) else PotoqFormat.dayHeader(row.dayKey, today)
    }
    val selectState = if (!selectionMode) {
        null
    } else {
        when (selection.countInDay(row.dayKey)) {
            0 -> DaySelectState.NONE
            row.count -> DaySelectState.ALL
            else -> DaySelectState.PARTIAL
        }
    }
    DateHeader(lead = lead, rest = rest, selectState = selectState, onToggleDay = { onToggleDay(row.dayKey) })
}

// 라이브러리가 줄어든 직후(예: 비움) 지난 프레임의 개수로 키를 물을 수 있다 → 범위 밖이면 자리 키.
private fun gridKey(rows: LazyPagingItems<TimelineRow>, layout: TimelineLayout, index: Int): Any =
    when (val row = if (index < rows.itemCount) rows.peek(index) else null) {
        is TimelineRow.DayHeader -> "h_${row.dayKey}"
        is TimelineRow.Cell -> row.item.ref.id
        null -> if (index < layout.totalItems && layout.isHeader(index)) "h_${layout.days[layout.dayPositionAt(index)]}" else "i_$index"
    }

private fun cellDescription(item: MediaItem): String = buildString {
    append(PotoqFormat.photoSpoken(item.takenAt, item.kind == MediaKind.VIDEO))
    item.durationMs?.let { append(", ").append(PotoqFormat.durationSpoken(it)) }
}

private const val HEADER = "header"
private const val CELL = "cell"

/**
 * 월별 단계의 그리드 번호 ↔ 타임라인 행 번호. 달의 첫 날짜가 아닌 머리글([skipped], 오름차순)을 뺀다.
 * 4만 장 기준 머리글 약 1,500개: 배열 하나, 찾기는 이분 탐색.
 */
private class MonthFold(layout: TimelineLayout) {
    private val skipped: IntArray = run {
        val out = ArrayList<Int>(layout.dayCount)
        for (d in 1 until layout.dayCount) if (layout.days[d] / 100 == layout.days[d - 1] / 100) out += layout.firstIndex[d]
        out.toIntArray()
    }

    /** 행 [rowCount] 개 중 그리드에 남는 수. */
    fun gridCount(rowCount: Int): Int = rowCount - countBelow(rowCount)

    /** 그리드 번호 → 행 번호: 앞에서 빠진 머리글 수만큼 민다. `skipped[i] - i` 는 줄지 않는다. */
    fun rowOf(g: Int): Int {
        var lo = 0
        var hi = skipped.size
        while (lo < hi) { // skipped[i] - i <= g 인 i 의 수
            val mid = (lo + hi) ushr 1
            if (skipped[mid] - mid <= g) lo = mid + 1 else hi = mid
        }
        return g + lo
    }

    /** 행 번호 → 그리드 번호(빠진 머리글이면 바로 뒤 사진 자리). */
    fun gridOf(row: Int): Int = row - countBelow(row)

    /** [skipped] 중 [limit] 보다 작은 수. */
    private fun countBelow(limit: Int): Int {
        var lo = 0
        var hi = skipped.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (skipped[mid] < limit) lo = mid + 1 else hi = mid
        }
        return lo
    }
}
