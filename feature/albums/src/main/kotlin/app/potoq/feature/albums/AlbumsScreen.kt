package app.potoq.feature.albums

import app.potoq.core.ui.motion.ContainerKey
import app.potoq.core.ui.motion.containerSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.potoq.core.designsystem.component.EmptyState
import app.potoq.core.designsystem.component.PermissionCard
import app.potoq.core.model.AccessLevel
import app.potoq.core.ui.permission.rememberMediaPermissionRequester
import app.potoq.core.ui.R as UiR
import app.potoq.core.designsystem.component.AlbumListItem
import app.potoq.core.designsystem.component.AlbumMark
import app.potoq.core.designsystem.component.AlbumTile
import app.potoq.core.designsystem.component.ConfirmDialog
import app.potoq.core.designsystem.component.PotoqTopBar
import app.potoq.core.designsystem.component.SectionHeader
import app.potoq.core.designsystem.component.SettingsItem
import app.potoq.core.designsystem.component.SuggestionButton
import app.potoq.core.designsystem.component.TopBarIcon
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.AlbumId
import app.potoq.core.model.AlbumSummary
import app.potoq.core.model.AlbumType
import app.potoq.core.model.BasicAlbum
import app.potoq.core.ui.album.AlbumNameSheet
import app.potoq.core.ui.format.AlbumNames
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.image.MediaImages
import app.potoq.core.ui.image.MediaThumbnail

data class AlbumsNav(
    val openAlbum: (AlbumId) -> Unit,
    val openTrash: () -> Unit,
    val openPlaceSuggestions: () -> Unit,
)

/** SC-07 앨범 탭: 기본 / 자동 분류 / 장소 / 내 앨범 / 폴더 / 보관함·휴지통. 빈 섹션은 숨긴다. */
@Composable
fun AlbumsScreen(nav: AlbumsNav, viewModel: AlbumsViewModel = hiltViewModel()) {
    val overview by viewModel.overview.collectAsStateWithLifecycle()
    val large by viewModel.largeScreen.collectAsStateWithLifecycle()
    val access by viewModel.access.collectAsStateWithLifecycle()
    val visibleCount by viewModel.visibleCount.collectAsStateWithLifecycle()
    val permission = rememberMediaPermissionRequester { viewModel.refreshPermission() }
    var creating by rememberSaveable { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<AlbumSummary?>(null) }
    var renaming by remember { mutableStateOf<AlbumSummary?>(null) }
    var deleting by remember { mutableStateOf<AlbumSummary?>(null) }
    val columns = if (large) 1 else 3

    Column(Modifier.fillMaxSize()) {
        PotoqTopBar(
            title = stringResource(R.string.al_title),
            actions = { TopBarIcon(PotoqIcons.Add, stringResource(R.string.al_new), { creating = true }) },
        )
        if (access == AccessLevel.NONE) {
            // 사진 탭과 같은 권한 화면(S2-27): 0장 앨범 목록을 늘어놓지 않는다.
            EmptyState(
                icon = PotoqIcons.NoPermission,
                title = stringResource(UiR.string.ui_no_permission),
                actionLabel = stringResource(if (permission.shouldOpenSettings) UiR.string.ui_open_settings else UiR.string.ui_allow_access),
                onAction = permission::request,
            )
            return@Column
        }
        val o = overview ?: return@Column
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (access == AccessLevel.PARTIAL) {
                header("partial") {
                    PermissionCard(
                        text = stringResource(UiR.string.ui_partial_count, PotoqFormat.photos(visibleCount)),
                        actionLabel = stringResource(UiR.string.ui_allow_all),
                        onAction = permission::request,
                    )
                }
            }
            albumCells("basics", o.basics, large, nav, onLong = null)
            if (o.categories.isNotEmpty()) {
                header("h_cat") { SectionHeader(stringResource(R.string.al_categories), inset = false) }
                albumRow("r_cat", o.categories, nav) { menuFor = it }
            }
            if (o.places.isNotEmpty() || o.placeSuggestionCount > 0) {
                header("h_place") {
                    SectionHeader(
                        stringResource(R.string.al_places),
                        trailing = if (o.placeSuggestionCount > 0) {
                            { SuggestionButton(stringResource(R.string.al_suggestions, o.placeSuggestionCount), nav.openPlaceSuggestions) }
                        } else {
                            null
                        },
                        inset = false,
                    )
                }
                if (o.places.isNotEmpty()) albumRow("r_place", o.places, nav) { menuFor = it }
            }
            val mine = o.userAlbums + o.smartAlbums
            if (mine.isNotEmpty()) {
                header("h_mine") { SectionHeader(stringResource(R.string.al_mine), inset = false) }
                albumCells("mine", mine, large, nav) { menuFor = it }
            }
            if (o.folders.isNotEmpty()) {
                header("h_folder") { SectionHeader(stringResource(R.string.al_folders), inset = false) }
                albumCells("folder", o.folders, large, nav) { menuFor = it }
            }
            header("archive") {
                SettingsItem(
                    title = stringResource(R.string.al_archive),
                    value = PotoqFormat.photos(o.archive.count),
                    icon = PotoqIcons.Archive,
                    onClick = { nav.openAlbum(AlbumId.Basic(BasicAlbum.ARCHIVE)) },
                )
            }
            header("trash") {
                SettingsItem(
                    title = stringResource(R.string.al_trash),
                    value = if (o.trash.count == 0) PotoqFormat.photos(0) else "${PotoqFormat.photos(o.trash.count)} · ${PotoqFormat.bytes(o.trash.totalBytes)}",
                    icon = PotoqIcons.Delete,
                    onClick = nav.openTrash,
                )
            }
        }
    }

    menuFor?.let { album ->
        Box {
            DropdownMenu(expanded = true, onDismissRequest = { menuFor = null }) {
                if (album.type == AlbumType.USER || album.type == AlbumType.SMART || album.type == AlbumType.PLACE) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.al_rename)) }, onClick = { renaming = album; menuFor = null })
                }
                DropdownMenuItem(
                    text = { Text(stringResource(if (album.isProtected) R.string.al_unprotect else R.string.al_protect)) },
                    onClick = { viewModel.setProtected(album, !album.isProtected); menuFor = null },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(if (album.isArchived) R.string.al_unarchive_album else R.string.al_archive_album)) },
                    onClick = { viewModel.setArchived(album, !album.isArchived); menuFor = null },
                )
                if (album.storedId() != null && album.type != AlbumType.CATEGORY) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.al_delete_album)) }, onClick = { deleting = album; menuFor = null })
                }
            }
        }
    }
    if (creating) {
        AlbumNameSheet(
            title = stringResource(R.string.al_new),
            initial = "",
            confirmLabel = stringResource(R.string.al_create),
            onConfirm = { name -> creating = false; viewModel.create(name) { nav.openAlbum(AlbumId.Stored(it)) } },
            onDismiss = { creating = false },
        )
    }
    renaming?.let { album ->
        AlbumNameSheet(
            title = stringResource(R.string.al_rename),
            initial = AlbumNames.of(album),
            confirmLabel = stringResource(R.string.al_rename),
            onConfirm = { viewModel.rename(album, it); renaming = null },
            onDismiss = { renaming = null },
        )
    }
    deleting?.let { album ->
        ConfirmDialog(
            title = stringResource(R.string.al_delete_q),
            text = stringResource(R.string.al_delete_note),
            confirmLabel = stringResource(R.string.al_delete),
            destructive = true,
            onConfirm = { viewModel.delete(album); deleting = null },
            onDismiss = { deleting = null },
        )
    }
}

private fun LazyGridScope.header(key: String, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = "header") { content() }
}

private fun LazyGridScope.albumCells(
    prefix: String,
    albums: List<AlbumSummary>,
    large: Boolean,
    nav: AlbumsNav,
    onLong: ((AlbumSummary) -> Unit)?,
) {
    items(albums, key = { "$prefix:${it.id.encode()}" }, contentType = { "album" }) { album ->
        if (large) {
            AlbumListItem(
                name = AlbumNames.of(album),
                count = PotoqFormat.photos(album.count),
                onClick = { nav.openAlbum(album.id) },
                onLongClick = onLong?.let { { it(album) } },
                modifier = Modifier.containerSource(ContainerKey.Album(album.id.encode())),
            ) { Cover(album) }
        } else {
            AlbumTile(
                name = AlbumNames.of(album),
                count = PotoqFormat.photos(album.count),
                onClick = { nav.openAlbum(album.id) },
                mark = album.mark(),
                onLongClick = onLong?.let { { it(album) } },
                modifier = Modifier.containerSource(ContainerKey.Album(album.id.encode())),
            ) { Cover(album) }
        }
    }
}

private fun LazyGridScope.albumRow(key: String, albums: List<AlbumSummary>, nav: AlbumsNav, onLong: (AlbumSummary) -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = "row") {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(end = 16.dp)) {
            items(albums, key = { it.id.encode() }) { album ->
                AlbumTile(
                    name = AlbumNames.of(album),
                    count = PotoqFormat.photos(album.count),
                    onClick = { nav.openAlbum(album.id) },
                    mark = album.mark(),
                    width = 112.dp,
                    onLongClick = { onLong(album) },
                    modifier = Modifier.containerSource(ContainerKey.Album(album.id.encode())),
                ) { Cover(album) }
            }
        }
    }
}

@Composable
private fun Cover(album: AlbumSummary) {
    album.cover?.let { MediaThumbnail(it, sizePx = MediaImages.LARGE) }
}

private fun AlbumSummary.mark(): AlbumMark = when {
    isProtected -> AlbumMark.PROTECTED
    isArchived -> AlbumMark.ARCHIVED
    basic == BasicAlbum.FAVORITES -> AlbumMark.FAVORITE
    basic == BasicAlbum.VIDEOS -> AlbumMark.VIDEO
    basic == BasicAlbum.RECENT -> AlbumMark.RECENT
    type == AlbumType.SMART -> AlbumMark.SAVED_SEARCH
    else -> AlbumMark.NONE
}

