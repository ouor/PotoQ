package app.potoq.feature.cleanup

import app.potoq.core.ui.motion.ContainerKey
import app.potoq.core.ui.motion.containerSource
import app.potoq.core.ui.format.isRaw
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.designsystem.component.EmptyState
import app.potoq.core.designsystem.component.PhotoCellFrame
import app.potoq.core.designsystem.component.PhotoCellState
import app.potoq.core.designsystem.component.PickMark
import app.potoq.core.designsystem.component.PotoqBigButton
import app.potoq.core.designsystem.component.PotoqTopBar
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.CleanupKind
import app.potoq.core.model.CleanupMember
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.image.MediaThumbnail
import app.potoq.core.ui.review.ReviewToken
import app.potoq.core.ui.selection.SelectionEffects
import app.potoq.core.ui.selection.TrashWarningSheet

/** 검토 화면 바깥 동작. [closeTrashed] 는 지운 사진을 정리 탭으로 넘겨 거기서 되돌리기 스낵바를 띄운다. */
data class ReviewNav(
    val close: () -> Unit,
    val closeTrashed: (List<MediaRef>) -> Unit,
    val openBundle: (CleanupKind, Long) -> Unit,
    val openViewer: (List<MediaRef>, MediaRef) -> Unit,
    /** 길게 눌러 뷰어로(하단에 남기기 | 지우기 표지 버튼). 마지막 인자 = [ReviewToken]. */
    val openReviewViewer: (List<MediaRef>, MediaRef, String) -> Unit = { refs, ref, _ -> openViewer(refs, ref) },
)

internal val CellShape = RoundedCornerShape(6.dp)
internal val CellGap = 3.dp

/**
 * SC-12R 정리 검토(S2-10, S2-11, DESIGN_SYSTEM 10.5 CleanupReview·DeleteCheck, L-marks-delete: 체크 = 지울 사진).
 * 모든 묶음을 세로로, 묶음마다 머리글 + 격자(최대 2줄, 넘치면 "+N"). 하단 버튼 하나가 지금 표지 그대로를 말한다.
 */
@Composable
fun ReviewScreen(kind: CleanupKind, nav: ReviewNav, viewModel: ReviewViewModel = hiltViewModel()) {
    LaunchedEffect(kind) { viewModel.start(kind) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    // 지운 뒤 곧바로 닫으므로 되돌리기 스낵바는 정리 탭이 띄운다.
    SelectionEffects(viewModel.selectionActions, onDone = {}, onTrashed = nav.closeTrashed, undoSnackbar = false)
    val warning by viewModel.warning.collectAsStateWithLifecycle()
    warning?.let { TrashWarningSheet(it, viewModel::resolveWarning) }

    val big = LocalDensity.current.fontScale >= 1.5f
    val columns = if (big || PotoqTheme.dimens.largeScreen) 3 else 4
    val s = state
    val seen by viewModel.seenCount.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    // 2B-04: 절반 이상 보인 묶음을 "봄"으로 센다.
    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            info.visibleItemsInfo.filter { item ->
                val mid = item.offset + item.size / 2
                mid >= info.viewportStartOffset && mid <= info.viewportEndOffset
            }.mapNotNull { it.key as? Long }
        }.collect { viewModel.markSeen(it) }
    }

    Column(Modifier.fillMaxSize()) {
        PotoqTopBar(
            title = stringResource(if (kind == CleanupKind.DUPLICATE) R.string.review_title_duplicate else R.string.review_title_burst),
            subtitle = s?.let { stringResource(R.string.review_subtitle, PotoqFormat.number(it.bundles.size)) },
            onBack = nav.close,
            navigationIcon = PotoqIcons.Close,
            navigationLabel = stringResource(R.string.pick_close),
            actions = { if (s != null && s.bundles.isNotEmpty()) ReviewMenu(viewModel) },
        )
        Box(Modifier.weight(1f)) {
            when {
                s == null -> ReviewLoading(columns)
                s.bundles.isEmpty() -> EmptyState(PotoqIcons.NothingToClean, stringResource(R.string.cleanup_nothing))
                else -> LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(s.bundles, key = { it.group.id }, contentType = { "bundle" }) { b ->
                        BundleBlock(
                            bundle = b,
                            columns = columns,
                            big = big,
                            onToggle = { ref -> viewModel.toggle(b, ref) },
                            onOpen = { nav.openBundle(kind, b.group.id) },
                            onView = { ref ->
                                viewModel.pin(b)
                                nav.openReviewViewer(b.group.members.map { it.item.ref }, ref, ReviewToken.of(kind.name, b.group.id))
                            },
                        )
                    }
                }
            }
        }
        if (s != null && s.bundles.isNotEmpty()) {
            ReviewFooter(s.discard.size, s.discardBytes, seen = seen, total = s.bundles.size) { viewModel.apply(onNothing = nav.close) }
        }
    }
}

/**
 * 하단 고정 버튼 하나: 지울 사진이 있으면 [N장 휴지통으로 · MB], 없으면 [완료]. 회색 상태 없음.
 * [total] 이 있고 덜 봤으면 버튼 위에 "93묶음 중 12묶음 봄"(2B-04, 문장형 경고 없이 숫자만). 다 보면 사라진다.
 */
@Composable
internal fun ReviewFooter(discardCount: Int, discardBytes: Long, seen: Int = 0, total: Int = 0, onClick: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (total > 0 && seen < total) {
                Text(
                    stringResource(R.string.review_seen, PotoqFormat.number(total), PotoqFormat.number(seen)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp),
                )
            }
            Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                PotoqBigButton(
                    if (discardCount == 0) {
                        stringResource(R.string.review_done)
                    } else {
                        stringResource(R.string.trash_n, PotoqFormat.photos(discardCount), PotoqFormat.bytes(discardBytes))
                    },
                    onClick,
                )
            }
        }
    }
}

@Composable
private fun ReviewMenu(viewModel: ReviewViewModel) {
    ReviewMenu(onKeepAll = viewModel::keepAll, onReset = viewModel::resetToRecommended)
}

/** 더보기: 모두 남기기 · 추천대로 되돌리기 (+ [extra] 항목, 오래된 캡처 기간 등). */
@Composable
internal fun ReviewMenu(onKeepAll: () -> Unit, onReset: () -> Unit, extra: @Composable (close: () -> Unit) -> Unit = {}) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(PotoqIcons.More, stringResource(R.string.cleanup_more)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.review_keep_all)) }, onClick = { open = false; onKeepAll() })
            DropdownMenuItem(text = { Text(stringResource(R.string.review_reset)) }, onClick = { open = false; onReset() })
            extra { open = false }
        }
    }
}

@Composable
private fun BundleBlock(
    bundle: ReviewBundle,
    columns: Int,
    big: Boolean,
    onToggle: (MediaRef) -> Unit,
    onOpen: () -> Unit,
    onView: (MediaRef) -> Unit,
) {
    val g = bundle.group
    val whenText = "${PotoqFormat.date(g.startMs)} ${PotoqFormat.time(g.startMs)}"
    // L-marks-delete(10.5 CleanupReview): "17장 중 15장 지움". 용량은 하단 버튼에만.
    val meta = stringResource(R.string.review_bundle_meta, PotoqFormat.photos(g.members.size), PotoqFormat.photos(bundle.discard.size))
    Column(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp)) {
        BundleHeader(whenText, meta, big, onOpen)
        val max = columns * 2
        val overflow = g.members.size > max
        val shown = if (overflow) g.members.take(max) else g.members
        shown.chunked(columns).forEachIndexed { row, cells ->
            Row(Modifier.fillMaxWidth().padding(top = if (row == 0) 4.dp else CellGap), horizontalArrangement = Arrangement.spacedBy(CellGap)) {
                cells.forEachIndexed { col, m ->
                    val index = row * columns + col
                    val cellModifier = Modifier.weight(1f)
                    if (overflow && index == max - 1) {
                        MoreTile(m, g.members.size - (max - 1), onOpen, cellModifier)
                    } else {
                        ReviewCell(
                            item = m.item,
                            inAlbum = m.inUserAlbum,
                            keep = m.item.ref in bundle.keep,
                            label = stringResource(R.string.review_cell, whenText, index + 1),
                            onToggle = { onToggle(m.item.ref) },
                            onLongPress = { onView(m.item.ref) },
                            modifier = cellModifier,
                        )
                    }
                }
                repeat(columns - cells.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun BundleHeader(whenText: String, meta: String, big: Boolean, onOpen: () -> Unit) {
    val numbers: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, softWrap = false)
            Icon(PotoqIcons.Chevron, stringResource(R.string.review_open_bundle), Modifier.padding(start = 8.dp).size(24.dp))
        }
    }
    val date: @Composable (Modifier) -> Unit = { m ->
        Text(whenText, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.MiddleEllipsis, modifier = m)
    }
    // 200%: 날짜 / 숫자 + › 두 줄.
    if (big) {
        Column(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 8.dp)) {
            date(Modifier)
            numbers()
        }
    } else {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onOpen), verticalAlignment = Alignment.CenterVertically) {
            date(Modifier.weight(1f))
            numbers()
        }
    }
}

/** DeleteCheck(10.5, L-marks-delete): 지울 사진 = 왼쪽 위 체크 + 70% 흐림, 남길 사진 = 빈 원. 두 상태뿐(그림은 PhotoCellFrame). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ReviewCell(
    item: MediaItem,
    inAlbum: Boolean,
    keep: Boolean,
    label: String,
    onToggle: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val stateText = stringResource(if (keep) R.string.review_state_keep else R.string.review_state_discard)
    val actionText = stringResource(if (keep) R.string.review_to_discard else R.string.review_to_keep)
    // 표지는 10.2 표(PhotoCellFrame): 남길 사진 KEEP, 지울 사진 TRASH, 내 앨범 사진 inAlbum.
    PhotoCellFrame(
        PhotoCellState(
            pick = if (keep) PickMark.KEEP else PickMark.TRASH,
            favorite = item.isFavorite,
            inAlbum = inAlbum,
            raw = item.isRaw,
        ),
        modifier
            .containerSource(ContainerKey.Media(item.ref), CellShape)
            .clip(CellShape)
            .combinedClickable(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onToggle()
                },
                onLongClick = onLongPress,
            )
            .clearAndSetSemantics {
                contentDescription = label
                stateDescription = stateText
                onClick(label = actionText) { onToggle(); true }
            },
    ) {
        MediaThumbnail(item.ref, Modifier.fillMaxSize(), placeholder = PotoqTheme.colors.photoPlaceholder)
    }
}

/** 넘친 묶음의 마지막 칸: 흐림 + "+N", 누르면 묶음 세부. */
@Composable
private fun MoreTile(member: CleanupMember, more: Int, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.review_more_tile, more)
    Box(
        modifier.aspectRatio(1f).clip(CellShape).clickable(onClick = onOpen).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        MediaThumbnail(member.item.ref, Modifier.fillMaxSize(), placeholder = PotoqTheme.colors.photoPlaceholder)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.58f)))
        Text(label, style = MaterialTheme.typography.titleLarge, color = Color.White)
    }
}

/** 불러오는 중: 머리글 자리 회색 막대 + 사진 칸 바탕색. */
@Composable
internal fun ReviewLoading(columns: Int, headers: Boolean = true) {
    val ph = PotoqTheme.colors.photoPlaceholder
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        repeat(3) {
            if (headers) Box(Modifier.padding(vertical = 14.dp).width(160.dp).height(16.dp).background(ph, RoundedCornerShape(4.dp)))
            repeat(2) { row ->
                Row(Modifier.fillMaxWidth().padding(top = if (row == 0 && headers) 0.dp else CellGap), horizontalArrangement = Arrangement.spacedBy(CellGap)) {
                    repeat(columns) { Box(Modifier.weight(1f).aspectRatio(1f).alpha(0.8f).background(ph, CellShape)) }
                }
            }
        }
    }
}
