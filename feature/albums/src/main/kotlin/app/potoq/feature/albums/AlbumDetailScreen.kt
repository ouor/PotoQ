package app.potoq.feature.albums

import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import app.potoq.core.designsystem.component.BarAction
import app.potoq.core.designsystem.component.ConfirmDialog
import app.potoq.core.designsystem.component.EmptyState
import app.potoq.core.designsystem.component.MenuAction
import app.potoq.core.designsystem.component.OverflowMenu
import app.potoq.core.designsystem.component.PotoqTopBar
import app.potoq.core.designsystem.component.ResultMetaRow
import app.potoq.core.designsystem.component.SelectionActionBar
import app.potoq.core.designsystem.component.SelectionTopBar
import app.potoq.core.designsystem.component.showUndo
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.AlbumId
import app.potoq.core.model.AlbumType
import app.potoq.core.model.BasicAlbum
import app.potoq.core.model.MediaRef
import app.potoq.core.ui.album.AlbumNameSheet
import app.potoq.core.ui.common.LocalAppChrome
import app.potoq.core.ui.common.PlatformConfirmationEffect
import app.potoq.core.ui.format.AlbumNames
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.grid.GridStep
import app.potoq.core.ui.grid.MediaGrid
import app.potoq.core.ui.rememberPlatformRequestLauncher
import kotlinx.coroutines.launch

data class AlbumDetailNav(
    val back: () -> Unit,
    val openViewer: (albumId: AlbumId, ref: MediaRef) -> Unit,
)

/** SC-08 앨범 상세: 이름 + 부제목(종류 · 보호됨/보관됨 · 장수) / 장수 + 전체 담기 / 날짜 머리글 그리드 / 선택 막대. */
@Composable
fun AlbumDetailScreen(albumArg: String, nav: AlbumDetailNav, viewModel: AlbumDetailViewModel = hiltViewModel()) {
    LaunchedEffect(albumArg) { viewModel.init(albumArg) }
    val album by viewModel.album.collectAsStateWithLifecycle()
    val layout by viewModel.layout.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val selectionMode by viewModel.selectionMode.collectAsStateWithLifecycle()
    val selectionBytes by viewModel.selectionBytes.collectAsStateWithLifecycle()
    val pending by viewModel.pending.collectAsStateWithLifecycle()
    val rows = viewModel.rows.collectAsLazyPagingItems()
    val chrome = LocalAppChrome.current
    var step by rememberSaveable { mutableStateOf(GridStep.DEFAULT) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberPlatformRequestLauncher { }
    PlatformConfirmationEffect(pending) { viewModel.onConfirmed(it) }
    BackHandler(selectionMode) { viewModel.clearSelection() }

    val removedFmt = stringResource(R.string.al_removed, "%s")
    val trashedFmt = stringResource(R.string.al_trashed, "%s")
    val undo = stringResource(R.string.al_undo)
    LaunchedEffect(Unit) {
        viewModel.eventFlow.collect { e ->
            when (e) {
                is AlbumEvent.Removed -> launch {
                    if (chrome.snackbar.showUndo(removedFmt.format(PotoqFormat.photos(e.refs.size)), undo)) viewModel.undoRemove(e.refs)
                }
                is AlbumEvent.Trashed -> launch {
                    if (chrome.snackbar.showUndo(trashedFmt.format(PotoqFormat.photos(e.refs.size)), undo)) viewModel.undoTrash(e.refs)
                }
                is AlbumEvent.Message -> launch { chrome.snackbar.showSnackbar(e.text) }
                is AlbumEvent.Launch -> launcher.launch(e.request)
            }
        }
    }

    val a = album
    val isArchiveBox = a?.basic == BasicAlbum.ARCHIVE
    val removable = a != null && (a.type == AlbumType.USER || a.type == AlbumType.PLACE || a.type == AlbumType.CATEGORY)
    val protectedLabel = stringResource(R.string.al_protected)
    val archivedLabel = stringResource(R.string.al_archived)

    Column(Modifier.fillMaxSize()) {
        if (selectionMode) {
            SelectionTopBar(
                countText = PotoqFormat.photos(selection.count),
                sizeText = selectionBytes.takeIf { it > 0 }?.let(PotoqFormat::bytes),
                onClose = viewModel::clearSelection,
            )
        } else {
            PotoqTopBar(
                title = a?.let(AlbumNames::of) ?: "",
                subtitle = a?.let {
                    listOfNotNull(
                        if (it.isProtected) protectedLabel else null,
                        if (it.isArchived) archivedLabel else null,
                    ).joinToString(" · ").ifEmpty { null }
                },
                onBack = nav.back,
                actions = {
                    if (a != null) {
                        val stored = a.storedId() != null && a.type != AlbumType.CATEGORY
                        OverflowMenu(
                            buildList {
                                add(MenuAction(stringResource(R.string.al_select), viewModel::startSelection))
                                if (stored) add(MenuAction(stringResource(R.string.al_rename), { renaming = true }))
                                if (!isArchiveBox) {
                                    add(MenuAction(stringResource(if (a.isProtected) R.string.al_unprotect else R.string.al_protect), { viewModel.setProtected(!a.isProtected) }))
                                    add(MenuAction(stringResource(if (a.isArchived) R.string.al_unarchive_album else R.string.al_archive_album), { viewModel.setArchived(!a.isArchived) }))
                                }
                                if (stored) add(MenuAction(stringResource(R.string.al_delete_album), { deleting = true }, danger = true))
                            },
                        )
                    }
                },
            )
        }
        Box(Modifier.weight(1f)) {
            val l = layout
            when {
                l == null || a == null -> Unit
                l.isEmpty -> EmptyState(PotoqIcons.NoPhotos, stringResource(R.string.al_empty))
                else -> MediaGrid(
                    rows = rows,
                    layout = l,
                    step = step,
                    selection = selection,
                    selectionMode = selectionMode,
                    onOpen = { item, _ -> nav.openViewer(a.id, item.ref) },
                    onSelectionChange = viewModel::setSelection,
                    onStepChange = { step = it },
                    onToggleDay = viewModel::toggleDay,
                    showDayCount = true,
                    topContent = if (selectionMode) {
                        null
                    } else {
                        {
                            ResultMetaRow(PotoqFormat.photos(l.mediaCount)) {
                                FilledTonalButton(onClick = viewModel::addAllToBasket) {
                                    Icon(PotoqIcons.Basket, null, Modifier.size(18.dp))
                                    Text(stringResource(R.string.al_add_all), modifier = Modifier.padding(start = 6.dp))
                                }
                            }
                        }
                    },
                )
            }
        }
        if (selectionMode) {
            val n = selection.count > 0
            SelectionActionBar(
                actions = buildList {
                    if (removable) add(BarAction(stringResource(R.string.al_remove), PotoqIcons.Close, viewModel::removeSelection, enabled = n))
                    if (isArchiveBox) add(BarAction(stringResource(R.string.al_unarchive_album), PotoqIcons.Unarchive, viewModel::unarchiveSelection, enabled = n))
                    add(BarAction(stringResource(R.string.al_share), PotoqIcons.Share, viewModel::shareSelection, enabled = n))
                    add(BarAction(stringResource(R.string.al_basket), PotoqIcons.Basket, viewModel::addSelectionToBasket, enabled = n))
                    add(BarAction(stringResource(R.string.al_trash_action), PotoqIcons.Delete, viewModel::trashSelection, enabled = n))
                },
            )
        }
    }

    if (renaming && a != null) {
        AlbumNameSheet(
            title = stringResource(R.string.al_rename),
            initial = AlbumNames.of(a),
            confirmLabel = stringResource(R.string.al_rename),
            onConfirm = { viewModel.rename(it); renaming = false },
            onDismiss = { renaming = false },
        )
    }
    if (deleting) {
        ConfirmDialog(
            title = stringResource(R.string.al_delete_q),
            text = stringResource(R.string.al_delete_note),
            confirmLabel = stringResource(R.string.al_delete),
            destructive = true,
            onConfirm = { deleting = false; viewModel.delete(nav.back) },
            onDismiss = { deleting = false },
        )
    }
}
