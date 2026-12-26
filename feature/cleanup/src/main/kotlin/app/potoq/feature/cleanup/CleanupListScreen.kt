package app.potoq.feature.cleanup

import app.potoq.core.ui.motion.ContainerKey
import app.potoq.core.ui.motion.containerSource
import app.potoq.core.ui.format.isRaw
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import app.potoq.core.designsystem.component.EmptyState
import app.potoq.core.designsystem.component.PhotoCellFrame
import app.potoq.core.designsystem.component.PhotoCellState
import app.potoq.core.designsystem.component.PotoqTopBar
import app.potoq.core.designsystem.component.StickyFooter
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.CleanupKind
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.ui.common.HideAppBottomBar
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.image.MediaThumbnail
import app.potoq.core.ui.selection.SelectionEffects
import app.potoq.core.ui.permission.rememberManageMediaPrompt

/**
 * 정리 후보 목록(흐린 사진·오래된 캡처·큰 동영상): 전부 미리 선택된 3열(큰 동영상은 미선택) /
 * 하단 고정 [N장 휴지통으로 · MB]. 탭 = 선택 바꾸기, 길게 = 크게 보기.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CleanupListScreen(
    kind: CleanupKind,
    back: () -> Unit,
    openViewer: (refs: List<MediaRef>, start: MediaRef) -> Unit,
    viewModel: CleanupListViewModel = hiltViewModel(),
) {
    LaunchedEffect(kind) { viewModel.start(kind) }
    val items = viewModel.items.collectAsLazyPagingItems()
    val card by viewModel.card.collectAsStateWithLifecycle()
    val pick by viewModel.pick.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    HideAppBottomBar(true)
    val manageMedia = rememberManageMediaPrompt()
    SelectionEffects(viewModel.selectionActions, onDone = {}, onTrashed = {
        viewModel.onTrashed()
        manageMedia.onTrashed()
    })

    val total = card?.count ?: items.itemCount
    val totalBytes = card?.bytes ?: 0L
    val n = pick.count(total)
    val loaded: () -> List<MediaRef> = { items.itemSnapshotList.items.map(MediaItem::ref) }

    Column(Modifier.fillMaxSize()) {
        PotoqTopBar(
            title = stringResource(kind.title),
            subtitle = card?.let { PotoqFormat.photos(it.count) },
            onBack = back,
            actions = {
                val all = n >= total && total > 0
                TextButton(onClick = { viewModel.selectAll(!all) }) {
                    Text(stringResource(if (all) R.string.select_none else R.string.select_all))
                }
            },
        )
        if (items.itemCount == 0 && card?.count == 0) {
            EmptyState(PotoqIcons.NothingToClean, stringResource(R.string.cleanup_nothing), Modifier.weight(1f))
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(items.itemCount, key = items.itemKey { "${it.ref.kind}:${it.ref.id}" }) { i ->
                    val item = items[i] ?: return@items
                    val selected = pick.isSelected(item.ref)
                    PhotoCellFrame(
                        PhotoCellState(
                            selectionMode = true,
                            selected = selected,
                            durationText = item.durationMs?.let(PotoqFormat::duration),
                            favorite = item.isFavorite,
                            raw = item.isRaw,
                        ),
                        Modifier
                            .containerSource(ContainerKey.Media(item.ref))
                            .semantics {
                                role = Role.Checkbox
                                this.selected = selected
                            }
                            .combinedClickable(
                                onClick = { viewModel.toggle(item) },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    openViewer(loaded(), item.ref)
                                },
                            ),
                    ) { MediaThumbnail(item.ref) }
                }
            }
            val bytes = if (totalBytes > 0) pick.bytes(totalBytes) else 0L
            StickyFooter(
                primaryLabel = if (n > 0) stringResource(R.string.trash_n, PotoqFormat.photos(n), PotoqFormat.bytes(bytes)) else stringResource(R.string.trash_none),
                onPrimary = { viewModel.trash(loaded()) },
                primaryEnabled = n > 0,
            )
        }
    }
}
