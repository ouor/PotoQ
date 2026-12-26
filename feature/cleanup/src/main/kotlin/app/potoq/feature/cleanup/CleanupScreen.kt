package app.potoq.feature.cleanup

import app.potoq.core.ui.motion.ContainerKey
import app.potoq.core.ui.motion.containerSource
import androidx.compose.runtime.LaunchedEffect
import app.potoq.core.ui.common.LocalAppChrome
import app.potoq.core.ui.selection.SelectionEffects
import app.potoq.core.model.MediaRefs
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.Flow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.designsystem.component.CleanupCard
import app.potoq.core.designsystem.component.EmptyState
import app.potoq.core.designsystem.component.PotoqTopBar
import app.potoq.core.designsystem.component.StorageSummaryCard
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.CandidateParams
import app.potoq.core.model.CleanupCard as CardModel
import app.potoq.core.model.CleanupKind
import app.potoq.core.model.CleanupSummary
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.image.MediaThumbnail
import app.potoq.core.ui.status.StatusBanner
import app.potoq.core.ui.status.StatusBannerActions

data class CleanupNav(
    val openPick: (CleanupKind, groupId: Long) -> Unit,
    val openList: (CleanupKind) -> Unit,
    val openTrash: () -> Unit,
    val openAnalysisSettings: () -> Unit,
    /** 오늘 찍은 사진 고르기(O-04): PickKey(PickKey.DAY, groupId). */
    val openDayPick: (groupId: Long) -> Unit = {},
    /** 검토 화면(SC-12R)이 휴지통으로 보낸 사진(MediaRefs.encode). 여기서 되돌리기 스낵바를 띄운다. */
    val reviewTrashed: Flow<String> = emptyFlow(),
)

/**
 * SC-11 정리 탭: "정리" + 분석 칩 / 저장 공간 막대("확보 가능 1.2GB") / 종류별 카드(장수·용량·미리보기) / 휴지통 줄.
 * 카드 설명 문구 없음 — 제목·숫자·미리보기가 말한다.
 */
@Composable
fun CleanupScreen(nav: CleanupNav, viewModel: CleanupViewModel = hiltViewModel()) {
    val summary by viewModel.summary.collectAsStateWithLifecycle()
    val bursts by viewModel.burstGroups.collectAsStateWithLifecycle()
    val duplicates by viewModel.duplicateGroups.collectAsStateWithLifecycle()
    val trash by viewModel.trash.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val banner by viewModel.banner.collectAsStateWithLifecycle()
    val access by viewModel.access.collectAsStateWithLifecycle()
    val params by viewModel.params.collectAsStateWithLifecycle()

    // 검토 화면에서 지우고 돌아오면 "1,191장 휴지통으로 옮김 [되돌리기]"(10초).
    SelectionEffects(viewModel.selectionActions, onDone = {})
    val chrome = LocalAppChrome.current
    val trashedFmt = stringResource(R.string.pick_trashed, "%s")
    val undoLabel = stringResource(R.string.pick_undo)
    LaunchedEffect(nav.reviewTrashed) {
        nav.reviewTrashed.collect { encoded -> viewModel.offerUndo(MediaRefs.decode(encoded)) }
    }
    // 되돌리기 대기는 뷰 모델에 있다: 회전·탭 이동으로 이 효과가 취소돼도 다시 붙으면 남은 시간만큼 다시 띄운다.
    val pendingUndo by viewModel.pendingUndo.collectAsStateWithLifecycle()
    LaunchedEffect(pendingUndo) {
        val p = pendingUndo ?: return@LaunchedEffect
        val left = p.until - System.currentTimeMillis()
        val acted = left > 0 && kotlinx.coroutines.withTimeoutOrNull(left) {
            chrome.snackbar.showSnackbar(
                trashedFmt.format(PotoqFormat.photos(p.refs.size)),
                actionLabel = undoLabel,
                duration = androidx.compose.material3.SnackbarDuration.Indefinite,
            )
        } == androidx.compose.material3.SnackbarResult.ActionPerformed
        if (acted) viewModel.selectionActions.undoTrash(p.refs)
        viewModel.undoFinished()
    }

    Column(Modifier.fillMaxSize()) {
        PotoqTopBar(
            title = stringResource(R.string.cleanup_title),
            // 분석 진행은 사진 탭 배너와 설정에만(S2-26).
            actions = {
                CleanupMenu(params.olderThanDays, viewModel, nav)
            },
        )
        if (access == app.potoq.core.model.AccessLevel.NONE) {
            NoMediaAccess(viewModel::refreshPermission)
            return@Column
        }
        val s = summary ?: return@Column
        // 확보 용량 큰 순(S2-13): GB 단위 큰 동영상 카드가 맨 위로 온다. 합계에서 빼는 것(A5)은 그대로.
        val cards = s.cards.filter { it.ready && it.count > 0 }.sortedByDescending { it.bytes }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (access == app.potoq.core.model.AccessLevel.PARTIAL) {
                item("access") { PartialMediaAccessCard(status?.total ?: 0, viewModel::refreshPermission) }
            }
            banner?.let { b -> item("banner") { StatusBanner(b, StatusBannerActions(onOpen = nav.openAnalysisSettings)) } }
            item("storage") { Storage(s, cards) }
            if (cards.isEmpty()) {
                item("empty") { EmptyState(PotoqIcons.NothingToClean, stringResource(R.string.cleanup_nothing)) }
            }
            items(cards, key = { it.kind.name }) { card ->
                val groups = when (card.kind) {
                    CleanupKind.SIMILAR_BURST -> bursts
                    CleanupKind.DUPLICATE -> duplicates
                    else -> emptyList()
                }
                CleanupCard(
                    title = stringResource(card.kind.title),
                    meta = meta(card, groups.size, params),
                    previewCount = card.previews.size.coerceAtMost(4),
                    onClick = {
                        // 묶음 종류는 모든 묶음을 한 번에 보는 검토 화면(SC-12R)으로. 나머지는 목록.
                        nav.openList(card.kind)
                    },
                    modifier = Modifier.containerSource(ContainerKey.Cleanup(card.kind.name), MaterialTheme.shapes.large),
                ) { i -> MediaThumbnail(card.previews[i]) }
            }
            if (trash.count > 0) {
                item("trash") {
                    ListItem(
                        modifier = Modifier.clickable(onClick = nav.openTrash),
                        leadingContent = { Icon(PotoqIcons.Delete, null) },
                        headlineContent = { Text(stringResource(R.string.cleanup_trash)) },
                        supportingContent = { Text(stringResource(R.string.cleanup_trash_meta, PotoqFormat.photos(trash.count), PotoqFormat.bytes(trash.totalBytes))) },
                        trailingContent = { Icon(PotoqIcons.Chevron, null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
        }
    }
}

@Composable
private fun Storage(s: CleanupSummary, cards: List<CardModel>) {
    val total = s.deviceTotalBytes.coerceAtLeast(1)
    val used = (s.deviceTotalBytes - s.deviceFreeBytes).coerceAtLeast(0)
    StorageSummaryCard(
        label = stringResource(R.string.cleanup_reclaimable),
        amount = PotoqFormat.bytes(s.reclaimableBytes),
        usedFraction = used / total.toFloat(),
        // 확보 가능이 전체의 1% 남짓이면 막대에서 안 보이므로 최소 폭을 준다(0이면 그리지 않음).
        freeUpFraction = if (s.reclaimableBytes <= 0) 0f else (s.reclaimableBytes / total.toFloat()).coerceAtLeast(MIN_FREE_UP).coerceAtMost(used / total.toFloat()),
        legend = listOf(
            stringResource(R.string.cleanup_used, PotoqFormat.bytes(used)) to PotoqTheme.colors.storageUsed,
            stringResource(R.string.cleanup_free_up, PotoqFormat.bytes(s.reclaimableBytes)) to PotoqTheme.colors.storageFreeUp,
            stringResource(R.string.cleanup_left, PotoqFormat.bytes(s.deviceFreeBytes)) to MaterialTheme.colorScheme.surfaceContainerHighest,
        ),
        // 2B-02: 합계 아래 카드마다 한 줄(카드와 같은 순서·같은 숫자, 큰 동영상 포함). 합계는 미리 고른 양만(L-one-count).
        breakdown = {
            if (cards.isNotEmpty()) androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))
            cards.forEach { card ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(card.kind.title),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis,
                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                    )
                    Text(PotoqFormat.bytes(card.bytes), style = MaterialTheme.typography.bodyMedium, softWrap = false)
                }
            }
        },
    )
}

@Composable
private fun meta(card: CardModel, groups: Int, params: CandidateParams): String {
    val n = PotoqFormat.photos(card.count)
    val b = PotoqFormat.bytes(card.bytes)
    return when (card.kind) {
        CleanupKind.SIMILAR_BURST -> stringResource(R.string.meta_groups, groups, n, b)
        CleanupKind.OLD_CAPTURE -> stringResource(R.string.meta_old, params.olderThanDays, n, b)
        CleanupKind.LARGE_VIDEO -> stringResource(R.string.meta_videos, card.count, b)
        else -> stringResource(R.string.meta_photos, n, b)
    }
}

internal val CleanupKind.title: Int
    get() = when (this) {
        CleanupKind.SIMILAR_BURST -> R.string.kind_burst
        CleanupKind.DUPLICATE -> R.string.kind_duplicate
        CleanupKind.BLURRY -> R.string.kind_blurry
        CleanupKind.OLD_CAPTURE -> R.string.kind_old_capture
        CleanupKind.LARGE_VIDEO -> R.string.kind_large_video
        else -> R.string.kind_burst // DAY_PICK(그 날 고르기) 등 카드에 나오지 않는 종류
    }

private const val MIN_FREE_UP = 0.02f

/** 더보기(SC-11): 오래된 캡처 기준 30/90/180일 + 오늘 찍은 사진 고르기(O-04, 오늘 2장 이상일 때만). */
@Composable
private fun CleanupMenu(days: Int, viewModel: CleanupViewModel, nav: CleanupNav) {
    var open by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    var todayGroup by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Long?>(null) }
    androidx.compose.runtime.LaunchedEffect(open) { if (open) todayGroup = viewModel.todayGroup() }
    androidx.compose.foundation.layout.Box {
        app.potoq.core.designsystem.component.TopBarIcon(PotoqIcons.More, stringResource(R.string.cleanup_more), { open = true })
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            todayGroup?.let { id ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(stringResource(R.string.cleanup_today_pick)) },
                    leadingIcon = { androidx.compose.material3.Icon(PotoqIcons.Keep, null) },
                    onClick = {
                        open = false
                        nav.openDayPick(id)
                    },
                )
                androidx.compose.material3.HorizontalDivider()
            }
            Text(
                stringResource(R.string.kind_old_capture),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            OLD_CAPTURE_DAYS.forEach { d ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(stringResource(R.string.cleanup_days, d)) },
                    trailingIcon = { if (d == days) androidx.compose.material3.Icon(PotoqIcons.Check, null) },
                    onClick = {
                        open = false
                        viewModel.setOldCaptureDays(d)
                    },
                )
            }
        }
    }
}

internal val OLD_CAPTURE_DAYS = listOf(30, 90, 180)
