package app.potoq.feature.cleanup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.designsystem.component.EmptyState
import app.potoq.core.designsystem.component.PotoqTopBar
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.CleanupKind
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.ui.common.HideAppBottomBar
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.permission.rememberManageMediaPrompt
import app.potoq.core.ui.selection.SelectionEffects

/**
 * 한 묶음짜리 정리 검토(SC-12R, 흐린 사진·오래된 캡처): 머리글 없이 4열 격자, 모두 지울 사진 표지로 시작.
 * 표지·하단 버튼·닫기 동작은 묶음 검토와 같다. 오래된 캡처는 더보기에서 기간(30/90/180일, S2-16)을 바꾼다.
 */
@Composable
fun SingleReviewScreen(
    kind: CleanupKind,
    close: () -> Unit,
    closeTrashed: (List<MediaRef>) -> Unit,
    openViewer: (refs: List<MediaRef>, start: MediaRef) -> Unit,
    /** 길게 눌러 뷰어로(하단에 남기기 | 지우기 표지 버튼). 마지막 인자 = ReviewToken. */
    openReviewViewer: (refs: List<MediaRef>, start: MediaRef, token: String) -> Unit = { refs, start, _ -> openViewer(refs, start) },
    viewModel: CleanupListViewModel = hiltViewModel(),
) {
    LaunchedEffect(kind) { viewModel.start(kind) }
    val items = viewModel.items.collectAsLazyPagingItems()
    val card by viewModel.card.collectAsStateWithLifecycle()
    val pick by viewModel.pick.collectAsStateWithLifecycle()
    val days by viewModel.days.collectAsStateWithLifecycle()
    HideAppBottomBar(true)
    val manageMedia = rememberManageMediaPrompt()
    // 지운 뒤 곧바로 정리 탭으로 돌아가므로 되돌리기 스낵바는 정리 탭이 띄운다.
    SelectionEffects(viewModel.selectionActions, onDone = {}, onTrashed = { refs ->
        viewModel.onTrashed()
        manageMedia.onTrashed()
        closeTrashed(refs)
    }, undoSnackbar = false)

    val big = LocalDensity.current.fontScale >= 1.5f
    val columns = if (big || PotoqTheme.dimens.largeScreen) 3 else 4
    val total = card?.count ?: items.itemCount
    val discard = pick.count(total)
    val discardBytes = card?.bytes?.let(pick::bytes) ?: 0L
    val loaded: () -> List<MediaRef> = { items.itemSnapshotList.items.map(MediaItem::ref) }
    val loading = items.itemCount == 0 && (card == null || items.loadState.refresh is LoadState.Loading)
    val empty = !loading && (items.itemCount == 0 || card?.count == 0)
    LaunchedEffect(loading) { if (!loading) viewModel.firstShown() }

    Column(Modifier.fillMaxSize()) {
        PotoqTopBar(
            title = stringResource(kind.title),
            subtitle = card?.let {
                if (kind == CleanupKind.OLD_CAPTURE) {
                    stringResource(R.string.single_review_old_subtitle, days, PotoqFormat.photos(it.count))
                } else {
                    PotoqFormat.photos(it.count)
                }
            },
            onBack = close,
            navigationIcon = PotoqIcons.Close,
            navigationLabel = stringResource(R.string.pick_close),
            actions = {
                if (!loading) {
                    ReviewMenu(
                        onKeepAll = { viewModel.selectAll(false) },
                        onReset = { viewModel.selectAll(true) },
                    ) { dismiss ->
                        if (kind == CleanupKind.OLD_CAPTURE) {
                            HorizontalDivider()
                            OLD_CAPTURE_DAYS.forEach { d ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.cleanup_days, d)) },
                                    trailingIcon = { if (d == days) Icon(PotoqIcons.Check, null) },
                                    onClick = {
                                        dismiss()
                                        viewModel.setOldCaptureDays(d)
                                    },
                                )
                            }
                        }
                    }
                }
            },
        )
        Box(Modifier.weight(1f)) {
            when {
                loading -> ReviewLoading(columns, headers = false)
                empty -> EmptyState(PotoqIcons.NothingToClean, stringResource(R.string.cleanup_nothing))
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    horizontalArrangement = Arrangement.spacedBy(CellGap),
                    verticalArrangement = Arrangement.spacedBy(CellGap),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(items.itemCount, key = items.itemKey { "${it.ref.kind}:${it.ref.id}" }, contentType = { "photo" }) { i ->
                        val item = items[i] ?: return@items
                        ReviewCell(
                            item = item,
                            inAlbum = false,
                            keep = !pick.isSelected(item.ref),
                            label = stringResource(R.string.review_cell, "${PotoqFormat.date(item.takenAt)} ${PotoqFormat.time(item.takenAt)}", i + 1),
                            onToggle = { viewModel.toggle(item) },
                            onLongPress = {
                                val shown = items.itemSnapshotList.items
                                viewModel.pinForViewer(shown)
                                val token = viewModel.viewerToken()
                                if (token != null) openReviewViewer(shown.map(MediaItem::ref), item.ref, token) else openViewer(loaded(), item.ref)
                            },
                        )
                    }
                }
            }
        }
        if (!loading && !empty) {
            ReviewFooter(discard, discardBytes) {
                if (discard == 0) close() else viewModel.trash(loaded())
            }
        }
    }
}
