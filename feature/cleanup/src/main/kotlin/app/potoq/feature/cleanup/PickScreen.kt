package app.potoq.feature.cleanup

import app.potoq.core.ui.motion.ContainerKey
import app.potoq.core.ui.motion.containerSource
import app.potoq.core.ui.format.isRaw
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.layout.heightIn
import app.potoq.core.designsystem.component.PhotoBadge
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.potoq.core.designsystem.component.PhotoCellFrame
import app.potoq.core.designsystem.component.PhotoCellState
import app.potoq.core.designsystem.component.PickMark
import app.potoq.core.designsystem.component.PotoqBigButton
import app.potoq.core.designsystem.component.PotoqTopBar
import app.potoq.core.designsystem.component.SegmentedToggle
import app.potoq.core.designsystem.component.TopBarIcon
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.CleanupGroup
import app.potoq.core.model.MediaRef
import app.potoq.core.model.MediaRefs
import app.potoq.core.ui.common.HideAppBottomBar
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.image.MediaImages
import app.potoq.core.ui.image.MediaThumbnail
import app.potoq.core.ui.selection.SelectionEffects
import app.potoq.core.ui.permission.rememberManageMediaPrompt
import app.potoq.core.ui.selection.TrashWarningSheet
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** 비교 보기 결과 키(feature:similar 의 COMPARE_KEEP 과 같은 값 — feature 끼리 의존하지 않으려고 따로 둔다). */
const val COMPARE_KEEP_RESULT = "compare.keep"

data class PickNav(
    val close: () -> Unit,
    val openViewer: (refs: List<MediaRef>, start: MediaRef) -> Unit,
    /** 비교 보기. 비교는 지우지 않고 남긴 사진만 돌려준다([keep] = 지금 표지로 시작). */
    val openCompare: (refs: List<MediaRef>, keep: Set<MediaRef>) -> Unit,
    /** 비교 보기에서 돌아온 남김(MediaRefs.encode). */
    val compareResults: Flow<String> = emptyFlow(),
)

/**
 * SC-12 고르기: [x] "묶음 3 / 41" (날짜·시간 · 8장) ‹ › / 모아 보기 · 한 장씩 · 비교 /
 * 3열(탭 = 남김, 길게 = 크게, 추천은 "선명" 표지) / 하단 [다음 묶음] [6장 휴지통으로 · 18MB].
 * 다 끝나면 "41 / 41" + 확보 용량 + [정리로 돌아가기].
 */
@Composable
fun PickScreen(
    kind: String,
    groupId: Long,
    nav: PickNav,
    /** 정리 검토(SC-12R)의 묶음 세부: 표지만 바꾸고 하단 버튼 없이 ← 로 돌아간다(지우기는 검토 화면에서). */
    fromReview: Boolean = false,
    viewModel: PickViewModel = hiltViewModel(),
) {
    LaunchedEffect(kind, groupId) { viewModel.start(kind, groupId) }
    LaunchedEffect(nav.compareResults) {
        nav.compareResults.collect { viewModel.onCompareResult(MediaRefs.decode(it)) }
    }
    val order by viewModel.order.collectAsStateWithLifecycle()
    val index by viewModel.index.collectAsStateWithLifecycle()
    val group by viewModel.group.collectAsStateWithLifecycle()
    val keep by viewModel.keep.collectAsStateWithLifecycle()
    val discard by viewModel.discard.collectAsStateWithLifecycle()
    val cursor by viewModel.cursor.collectAsStateWithLifecycle()
    val mode by viewModel.mode.collectAsStateWithLifecycle()
    val freed by viewModel.freed.collectAsStateWithLifecycle()
    val warning by viewModel.warning.collectAsStateWithLifecycle()
    HideAppBottomBar(true)
    val manageMedia = rememberManageMediaPrompt()
    SelectionEffects(viewModel.selectionActions, onDone = {}, onTrashed = { manageMedia.onTrashed() })
    warning?.let { TrashWarningSheet(it, viewModel::resolveWarning) }

    if (order.isEmpty()) return
    if (index >= order.size) {
        Done(order.size, freed, nav.close)
        return
    }
    val g = group
    val single = mode == PickMode.SINGLE && g != null && cursor < g.members.size

    Column(Modifier.fillMaxSize()) {
        PotoqTopBar(
            // 오늘 찍은 사진 고르기(O-04)는 묶음 번호 대신 "오늘 찍은 사진 N장".
            title = if (kind == PickViewModel.DAY && g != null) {
                stringResource(R.string.pick_day_title, PotoqFormat.photos(g.members.size))
            } else {
                stringResource(R.string.pick_group, index + 1, order.size)
            },
            subtitle = g?.let {
                if (single) {
                    stringResource(R.string.pick_position, cursor + 1, it.members.size)
                } else {
                    stringResource(R.string.pick_sub, "${PotoqFormat.date(it.startMs)} ${PotoqFormat.time(it.startMs)}", PotoqFormat.photos(it.members.size))
                }
            },
            onBack = nav.close,
            navigationIcon = if (fromReview) PotoqIcons.Back else PotoqIcons.Close,
            navigationLabel = stringResource(if (fromReview) app.potoq.core.designsystem.R.string.ds_back else R.string.pick_close),
            actions = {
                // 2B-19: 오늘 고르기 한 장씩은 [끝내기] — 남은 사진은 지금 표지 그대로 두고 결과 격자로.
                if (kind == PickViewModel.DAY && single) {
                    TextButton(onClick = { viewModel.setMode(PickMode.GRID) }) { Text(stringResource(R.string.pick_finish)) }
                }
                if (order.size > 1) {
                    TopBarIcon(PotoqIcons.Chevron, stringResource(R.string.pick_prev), { viewModel.go(-1) }, Modifier.rotate(180f), enabled = index > 0)
                    TopBarIcon(PotoqIcons.Chevron, stringResource(R.string.pick_next), { viewModel.go(1) }, enabled = index < order.size - 1)
                }
            },
        )
        SegmentedToggle(
            options = listOf(stringResource(R.string.pick_grid), stringResource(R.string.pick_single), stringResource(R.string.pick_compare)),
            selectedIndex = if (single) 1 else 0,
            onSelect = { i ->
                when (i) {
                    0 -> viewModel.setMode(PickMode.GRID)
                    1 -> viewModel.setMode(PickMode.SINGLE)
                    else -> g?.let {
                        val refs = compareRefs(it, keep)
                        viewModel.openingCompare(refs)
                        nav.openCompare(refs, keep.filterTo(LinkedHashSet()) { r -> r in refs })
                    }
                }
            },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        Box(Modifier.weight(1f)) {
            when {
                g == null -> Unit
                single -> Single(g, cursor, viewModel)
                else -> Grid(g, keep, discard, viewModel::toggleKeep) { nav.openViewer(g.members.map { it.item.ref }, it) }
            }
        }
        if (g != null && !single && !fromReview) Footer(g, keep, isLast = index >= order.size - 1, viewModel)
    }
}

private fun compareRefs(g: CleanupGroup, keep: Set<MediaRef>): List<MediaRef> {
    val refs = g.members.map { it.item.ref }
    val first = (listOfNotNull(g.recommended) + keep).distinct()
    return (first + refs).distinct().take(4)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Grid(g: CleanupGroup, keep: Set<MediaRef>, discard: Set<MediaRef>, onToggle: (MediaRef) -> Unit, onOpen: (MediaRef) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val toKeep = stringResource(R.string.review_to_keep)
    val toDiscard = stringResource(R.string.review_to_discard)
    val keptText = stringResource(R.string.review_state_keep)
    val discardText = stringResource(R.string.review_state_discard)
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(g.members, key = { "${it.item.ref.kind}:${it.item.ref.id}" }) { m ->
            val ref = m.item.ref
            val kept = ref in keep
            PhotoCellFrame(
                PhotoCellState(
                    pick = if (kept) PickMark.KEEP else PickMark.TRASH,
                    favorite = m.item.isFavorite,
                    inAlbum = m.inUserAlbum,
                    raw = m.item.isRaw,
                ),
                Modifier
                    .containerSource(ContainerKey.Media(ref))
                    // L-marks-delete: 체크 = 지울 사진. TalkBack 은 "지울 사진" / "남길 사진".
                    .semantics {
                        role = Role.Checkbox
                        selected = !kept
                        stateDescription = if (kept) keptText else discardText
                    }
                    .combinedClickable(
                        onClickLabel = if (kept) toDiscard else toKeep,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onToggle(ref)
                        },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onOpen(ref)
                        },
                    ),
            ) { MediaThumbnail(ref, sizePx = MediaImages.LARGE) }
        }
    }
}

@Composable
private fun Single(g: CleanupGroup, cursor: Int, viewModel: PickViewModel) {
    val m = g.members[cursor]
    val context = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        // 위 ^ / 아래 v: 밀 수 있는 방향만 보여 준다(설명 문구 없이).
        Icon(PotoqIcons.Expand, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.align(Alignment.CenterHorizontally).rotate(180f))
        SwipePickCard(onDecide = viewModel::decide, modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
            AsyncImage(
                model = ImageRequest.Builder(context).data(MediaImages.contentUri(m.item.ref)).size(1440).build(),
                contentDescription = PotoqFormat.time(m.item.takenAt),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (m.isRecommended) {
                PhotoBadge(stringResource(app.potoq.core.designsystem.R.string.ds_sharp), PotoqIcons.Sharp, Modifier.align(Alignment.BottomStart).padding(12.dp))
            }
        }
        Icon(PotoqIcons.Expand, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterHorizontally))
        androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
            Row(
                Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 되돌리기는 아이콘만(이름은 TalkBack), 두 결정 버튼은 아이콘을 글자 위에 얹어 글자 폭을 다 쓴다(큰 글씨에서도 안 잘리게).
                androidx.compose.material3.IconButton(onClick = viewModel::undoDecision, enabled = cursor > 0, modifier = Modifier.size(56.dp)) {
                    Icon(PotoqIcons.Undo, stringResource(R.string.pick_undo))
                }
                FilledTonalButton(
                    onClick = { viewModel.decide(false) },
                    contentPadding = DecisionPadding,
                    modifier = Modifier.weight(1f).heightIn(min = 64.dp),
                ) {
                    DecisionLabel(PotoqIcons.Discard, stringResource(R.string.pick_discard))
                }
                androidx.compose.material3.Button(
                    onClick = { viewModel.decide(true) },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.tertiary,
                        contentColor = MaterialTheme.colorScheme.onTertiary,
                    ),
                    contentPadding = DecisionPadding,
                    modifier = Modifier.weight(1f).heightIn(min = 64.dp),
                ) {
                    DecisionLabel(PotoqIcons.Keep, stringResource(R.string.pick_keep))
                }
            }
        }
    }
}

@Composable
private fun Footer(g: CleanupGroup, keep: Set<MediaRef>, isLast: Boolean, viewModel: PickViewModel) {
    val rest = g.members.filterNot { it.item.ref in keep }
    androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // 2B-19(SC-12 #4): 지울 게 있을 때만 보조 [다음 묶음](지우지 않고 넘어감). 마지막 묶음에는 없다.
            if (rest.isNotEmpty() && !isLast) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = viewModel::skipGroup) { Text(stringResource(R.string.pick_next)) }
                }
            }
            // 다 남기면 지울 게 없으니 "다음 묶음"으로 바뀐다(apply 가 건너뛴다).
            PotoqBigButton(
                if (rest.isEmpty()) {
                    stringResource(R.string.pick_next)
                } else {
                    stringResource(R.string.trash_n, PotoqFormat.photos(rest.size), PotoqFormat.bytes(rest.sumOf { it.item.sizeBytes }))
                },
                viewModel::apply,
                enabled = keep.isNotEmpty(),
            )
        }
    }
}

@Composable
private fun Done(total: Int, freed: Long, close: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(PotoqIcons.Done, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(64.dp))
        Text(stringResource(R.string.pick_done_title, total), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 16.dp))
        if (freed > 0) {
            Text(
                stringResource(R.string.pick_done_freed, PotoqFormat.bytes(freed)),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Spacer(Modifier.size(32.dp))
        PotoqBigButton(stringResource(R.string.pick_back_to_cleanup), close)
    }
}

private val DecisionPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 6.dp)

@Composable
private fun DecisionLabel(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 2, textAlign = TextAlign.Center)
    }
}
