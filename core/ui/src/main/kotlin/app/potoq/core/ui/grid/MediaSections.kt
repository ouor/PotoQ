package app.potoq.core.ui.grid

import app.potoq.core.ui.format.isRaw
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import app.potoq.core.designsystem.component.DateHeader
import app.potoq.core.designsystem.component.DaySelectState
import app.potoq.core.designsystem.component.PhotoCellFrame
import app.potoq.core.designsystem.component.PhotoCellState
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.model.MotionKind
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.image.MediaImages
import app.potoq.core.ui.image.MediaThumbnail
import app.potoq.core.ui.motion.ContainerKey
import app.potoq.core.ui.motion.containerSource

/*
 * 목록(List<MediaItem>) 기반 그리드 섹션. 검색 결과·비슷한 사진·정리 목록처럼 Paging 타임라인이 아닌 결과 화면용.
 * 한 LazyVerticalGrid 안에 카드·머리글·칸을 자유롭게 섞을 수 있게 LazyGridScope 확장으로 둔다.
 * 칸 표현은 [MediaGrid] 와 같다(PhotoCellFrame + MediaThumbnail): 탭 = 열기(선택 모드면 토글), 길게 누름 = 선택 시작.
 */

/** 그리드 가로 전체를 쓰는 한 칸(카드, 접힘 줄 등). */
fun LazyGridScope.fullSpan(key: Any, contentType: Any? = null, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = contentType) { content() }
}

/** 묶음 머리글 원 상태: 섹션 [refs] 중 몇 장이 선택됐나. */
fun MediaSelection.stateOf(refs: Collection<MediaRef>): DaySelectState {
    val n = refs.count { it in this }
    return when {
        n == 0 -> DaySelectState.NONE
        n == refs.size -> DaySelectState.ALL
        else -> DaySelectState.PARTIAL
    }
}

/** 원 누름: 전부 선택돼 있으면 풀고, 아니면 전부 선택. */
fun MediaSelection.toggleAll(items: List<MediaItem>): MediaSelection =
    if (items.all { it.ref in this }) minus(items.map { it.ref }) else plus(items)

/** 묶음 머리글 "11월 25일 수요일 · 4장" + 오른쪽 원(그 묶음 전체 선택). [selectState] null 이면 원 없음. */
fun LazyGridScope.mediaHeader(
    key: Any,
    lead: String,
    rest: String?,
    selectState: DaySelectState?,
    onToggle: () -> Unit,
) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
        DateHeader(lead = lead, rest = rest, selectState = selectState, onToggleDay = onToggle)
    }
}

/**
 * 사진 칸들.
 * @param below 칸 아래 한 줄(검색 글자 미리보기). null 이면 없음.
 * @param stateOf 기본 표지 대신 칸 상태를 바꾸고 싶을 때(고르기 표지 등).
 */
@OptIn(ExperimentalFoundationApi::class)
fun LazyGridScope.mediaCells(
    items: List<MediaItem>,
    keyPrefix: String,
    selection: MediaSelection,
    selectionMode: Boolean,
    onOpen: (MediaItem) -> Unit,
    onSelectionChange: (MediaSelection) -> Unit,
    badges: CellBadges = CellBadges(favorite = true, sent = true),
    sizePx: Int = MediaImages.SMALL,
    below: (@Composable (MediaItem) -> Unit)? = null,
) {
    items(items.size, key = { "$keyPrefix${items[it].ref.id}" }, contentType = { "cell" }) { i ->
        val item = items[i]
        val selected = item.ref in selection
        val haptics = LocalHapticFeedback.current
        val spoken = remember(item.ref) { spokenOf(item) }
        Column {
            PhotoCellFrame(
                state = PhotoCellState(
                    selectionMode = selectionMode,
                    selected = selected,
                    durationText = item.durationMs?.let(PotoqFormat::duration),
                    motion = item.motion != MotionKind.NONE,
                    favorite = badges.favorite && item.isFavorite,
                    sent = badges.sent && item.isSent,
                    raw = item.isRaw,
                ),
                modifier = Modifier
                    .containerSource(remember(item.ref) { ContainerKey.Media(item.ref) })
                    .semantics(mergeDescendants = true) {
                        contentDescription = spoken
                        this.selected = selected
                    }
                    .combinedClickable(
                        onClick = { if (selectionMode) onSelectionChange(selection.toggle(item)) else onOpen(item) },
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onSelectionChange(selection.toggle(item))
                        },
                    ),
            ) { MediaThumbnail(item.ref, sizePx = sizePx) }
            below?.invoke(item)
        }
    }
}

private fun spokenOf(item: MediaItem): String = buildString {
    append(PotoqFormat.photoSpoken(item.takenAt, item.kind == MediaKind.VIDEO))
    item.durationMs?.let { append(", ").append(PotoqFormat.durationSpoken(it)) }
}
