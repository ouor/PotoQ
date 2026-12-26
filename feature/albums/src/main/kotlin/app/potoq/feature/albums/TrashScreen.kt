package app.potoq.feature.albums

import app.potoq.core.ui.motion.ContainerKey
import app.potoq.core.ui.motion.containerSource
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import app.potoq.core.designsystem.PotoqTheme
import app.potoq.core.designsystem.component.BarAction
import app.potoq.core.designsystem.component.ConfirmDialog
import app.potoq.core.designsystem.component.DateHeader
import app.potoq.core.designsystem.component.EmptyState
import app.potoq.core.designsystem.component.MenuAction
import app.potoq.core.designsystem.component.OverflowMenu
import app.potoq.core.designsystem.component.PhotoCellFrame
import app.potoq.core.designsystem.component.PhotoCellState
import app.potoq.core.designsystem.component.PotoqTopBar
import app.potoq.core.designsystem.component.SelectionActionBar
import app.potoq.core.designsystem.component.SelectionTopBar
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.ui.common.LocalAppChrome
import app.potoq.core.ui.selection.SelectionEffects
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.image.MediaImages
import app.potoq.core.ui.image.MediaThumbnail
import kotlinx.coroutines.launch

/** SC-13 휴지통: 남은 일수 머리글("3일 남음 · 12장" 대신 일수만, 장수는 상단 막대) + 4열 그리드. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrashScreen(back: () -> Unit, openViewer: (MediaRef) -> Unit, viewModel: TrashViewModel = hiltViewModel()) {
    val items = viewModel.items.collectAsLazyPagingItems()
    val summary by viewModel.summary.collectAsStateWithLifecycle()
    val selected by viewModel.selected.collectAsStateWithLifecycle()
    val selectionMode by viewModel.selectionMode.collectAsStateWithLifecycle()
    val chrome = LocalAppChrome.current
    var confirm by remember { mutableStateOf<List<MediaRef>?>(null) }
    SelectionEffects(viewModel.actionsFlow, onDone = viewModel::clearSelection)
    BackHandler(selectionMode) { viewModel.clearSelection() }

    val restoredFmt = stringResource(R.string.trash_restored, "%s")
    LaunchedEffect(Unit) {
        viewModel.eventFlow.collect { e ->
            when (e) {
                is TrashEvent.Restored -> launch { chrome.snackbar.showSnackbar(restoredFmt.format(PotoqFormat.photos(e.count))) }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (selectionMode) {
            SelectionTopBar(countText = PotoqFormat.photos(selected.size), onClose = viewModel::clearSelection)
        } else {
            PotoqTopBar(
                title = stringResource(R.string.al_trash),
                subtitle = if (summary.count > 0) "${PotoqFormat.photos(summary.count)} · ${PotoqFormat.bytes(summary.totalBytes)}" else null,
                onBack = back,
                actions = {
                    if (summary.count > 0) {
                        TextButton(onClick = viewModel::startSelection) { Text(stringResource(R.string.al_select)) }
                        OverflowMenu(
                            listOf(
                                MenuAction(stringResource(R.string.trash_empty_all), {
                                    confirm = (0 until items.itemCount).mapNotNull { items.peek(it)?.item?.ref }
                                }, PotoqIcons.DeleteForever, danger = true),
                            ),
                        )
                    }
                },
            )
        }
        Box(Modifier.weight(1f)) {
            if (summary.count == 0 && items.itemCount == 0) {
                EmptyState(PotoqIcons.Delete, stringResource(R.string.trash_is_empty))
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    contentPadding = PaddingValues(bottom = 96.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    for (i in 0 until items.itemCount) {
                        // 남은 날짜를 구간으로 묶는다(S2-22): 하루 한 장씩 지운 경우에도 줄이 날마다 끊기지 않게.
                        val prev = if (i > 0) items.peek(i - 1)?.daysLeft?.let(::trashBucket) else null
                        val days = items.peek(i)?.daysLeft
                        if (days != null && trashBucket(days) != prev) {
                            // 같은 남은 날짜 묶음의 장수(아직 안 읽힌 칸이 끼어 있으면 생략).
                            var n = 0
                            var known = true
                            for (j in i until items.itemCount) {
                                val d = items.peek(j)
                                if (d == null) { known = false; break }
                                if (trashBucket(d.daysLeft) != trashBucket(days)) break
                                n++
                            }
                            item(key = "h_${days}_$i", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                                DateHeader(
                                    lead = if (days <= 0) stringResource(R.string.trash_today) else stringResource(R.string.trash_days_left, days),
                                    rest = if (known) PotoqFormat.photos(n) else null,
                                )
                            }
                        }
                        item(key = items.peek(i)?.item?.ref?.let { "${it.kind}:${it.id}" } ?: "p_$i", contentType = "cell") {
                            val t = items[i]
                            Box(
                                Modifier.aspectRatio(1f).background(PotoqTheme.colors.photoPlaceholder).combinedClickable(
                                    onClick = {
                                        val ref = t?.item?.ref ?: return@combinedClickable
                                        if (selectionMode) viewModel.toggle(ref) else openViewer(ref)
                                    },
                                    onLongClick = { t?.item?.ref?.let(viewModel::toggle) },
                                ),
                            ) {
                                if (t != null) {
                                    PhotoCellFrame(
                                        PhotoCellState(
                                            selectionMode = selectionMode,
                                            selected = t.item.ref in selected,
                                            durationText = t.item.durationMs?.takeIf { t.item.kind == MediaKind.VIDEO }?.let(PotoqFormat::duration),
                                        ),
                                        Modifier.containerSource(ContainerKey.Media(t.item.ref)),
                                    ) { MediaThumbnail(t.item.ref, sizePx = MediaImages.SMALL) }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (selectionMode) {
            val n = selected.isNotEmpty()
            SelectionActionBar(
                actions = listOf(
                    BarAction(stringResource(R.string.trash_restore), PotoqIcons.Restore, viewModel::restoreSelected, enabled = n),
                    BarAction(stringResource(R.string.trash_delete_forever), PotoqIcons.DeleteForever, { confirm = selected.toList() }, enabled = n, danger = true),
                ),
            )
        }
    }

    confirm?.let { refs ->
        ConfirmDialog(
            title = stringResource(R.string.trash_forever_q, PotoqFormat.photos(refs.size)),
            text = stringResource(R.string.trash_cannot_undo),
            confirmLabel = stringResource(R.string.trash_delete_forever),
            destructive = true,
            onConfirm = { confirm = null; viewModel.deleteForever(refs) },
            onDismiss = { confirm = null },
        )
    }
}

/** 휴지통 묶음: 오늘 / 7일 안 / 14일 안 / 그 뒤. 머리글은 묶음 첫 사진의 남은 날짜("3일 남음"). */
internal fun trashBucket(daysLeft: Int): Int = when {
    daysLeft <= 0 -> 0
    daysLeft <= 7 -> 1
    daysLeft <= 14 -> 2
    else -> 3
}
