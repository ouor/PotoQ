package app.potoq.feature.albums

import app.potoq.core.ui.image.MediaThumbnail
import app.potoq.core.model.AppChip
import app.potoq.core.designsystem.component.PotoqBigButton
import app.potoq.core.designsystem.component.SectionHeader
import app.potoq.core.designsystem.component.PhotoCellState
import app.potoq.core.designsystem.component.PhotoCellFrame
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.clickable
import app.potoq.core.ui.grid.toggleAll
import app.potoq.core.ui.grid.stateOf
import app.potoq.core.ui.grid.mediaHeader
import app.potoq.core.ui.grid.mediaCells
import app.potoq.core.ui.grid.fullSpan
import app.potoq.core.ui.grid.MediaSelection
import app.potoq.core.model.SentFilter
import app.potoq.core.model.SearchResult
import app.potoq.core.model.MediaSource
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaFilter
import app.potoq.core.designsystem.component.PotoqSearchField
import app.potoq.core.designsystem.component.ConditionChip
import androidx.compose.runtime.remember
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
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
import app.potoq.core.ui.format.AlbumNames
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.grid.GridStep
import app.potoq.core.ui.grid.MediaGrid
import app.potoq.core.ui.permission.rememberManageMediaPrompt
import app.potoq.core.ui.selection.SelectionEffects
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
    val rows = viewModel.rows.collectAsLazyPagingItems()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val period by viewModel.period.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val appChips by viewModel.appChips.collectAsStateWithLifecycle()
    val suggestions by viewModel.fillSuggestions.collectAsStateWithLifecycle()
    val smartQuery by viewModel.smartQuery.collectAsStateWithLifecycle()
    var editingQuery by rememberSaveable { mutableStateOf(false) }
    val chrome = LocalAppChrome.current
    var step by rememberSaveable { mutableStateOf(GridStep.DEFAULT) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    // 지우기 전 경고·시스템 확인·휴지통 되돌리기·공유. 끝나면 선택을 푼다.
    val manageMedia = rememberManageMediaPrompt()
    SelectionEffects(viewModel.actionsFlow, onDone = viewModel::clearSelection, onTrashed = { manageMedia.onTrashed() })
    BackHandler(selectionMode) { viewModel.clearSelection() }

    val removedFmt = stringResource(R.string.al_removed, "%s")
    val undo = stringResource(R.string.al_undo)
    LaunchedEffect(Unit) {
        viewModel.eventFlow.collect { e ->
            when (e) {
                is AlbumEvent.Removed -> launch {
                    if (chrome.snackbar.showUndo(removedFmt.format(PotoqFormat.photos(e.refs.size)), undo)) viewModel.undoRemove(e.refs)
                }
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
                                if (smartQuery != null) add(MenuAction(stringResource(R.string.ad_edit_query), { editingQuery = true }))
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
        val narrowed = query.isNotBlank() || filter != AlbumNoConditions
        if (!selectionMode && a != null && (a.count > 0 || narrowed)) {
            AlbumSearchHeader(
                query = query,
                onQuery = viewModel::setQuery,
                filter = filter,
                period = period,
                onPeriod = viewModel::setPeriod,
                onSent = viewModel::setSent,
                onSource = viewModel::setSource,
                appChips = appChips,
                onToggleApp = viewModel::toggleApp,
            )
        }
        Box(Modifier.weight(1f)) {
            val l = layout
            val r = results
            when {
                l == null || a == null -> Unit
                r != null -> AlbumSearchResults(
                    result = r,
                    selection = selection,
                    selectionMode = selectionMode,
                    onOpen = { nav.openViewer(a.id, it.ref) },
                    onSelectionChange = viewModel::setSelection,
                    onAddAll = viewModel::addAllToBasket,
                )
                l.isEmpty && narrowed -> EmptyState(PotoqIcons.NoResults, stringResource(R.string.ad_no_results))
                l.isEmpty -> EmptyState(PotoqIcons.NoPhotos, stringResource(R.string.al_empty))
                else -> MediaGrid(
                    rows = rows,
                    layout = l,
                    monthHeaders = true, // S2-22: 앨범·보관함은 달 머리글로 칸을 이어 채운다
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
                            CountRow(l.mediaCount, viewModel::addAllToBasket)
                        }
                    },
                    bottomContent = if (selectionMode || narrowed || suggestions.isEmpty()) {
                        null
                    } else {
                        { FillSuggestions(suggestions, viewModel::addSuggestions) }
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
    val q = smartQuery
    if (editingQuery && q != null) {
        AlbumNameSheet(
            title = stringResource(R.string.ad_edit_query),
            initial = q.text,
            confirmLabel = stringResource(R.string.ad_save),
            onConfirm = { viewModel.updateSmartText(it); editingQuery = false },
            onDismiss = { editingQuery = false },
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


/** "46장" + [전체 담기]. */
@Composable
private fun CountRow(count: Int, onAddAll: () -> Unit) {
    ResultMetaRow(PotoqFormat.photos(count), Modifier.padding(end = 8.dp)) {
        FilledTonalButton(onClick = onAddAll) {
            Icon(PotoqIcons.Basket, null, Modifier.size(18.dp))
            Text(stringResource(R.string.al_add_all), modifier = Modifier.padding(start = 6.dp))
        }
    }
}

/** 앨범 안 검색창 + 조건 칩(기간 / 보냄 / 출처). */
@Composable
private fun AlbumSearchHeader(
    query: String,
    onQuery: (String) -> Unit,
    filter: MediaFilter,
    period: AlbumPeriod?,
    onPeriod: (AlbumPeriod?) -> Unit,
    onSent: (SentFilter) -> Unit,
    onSource: (MediaSource?) -> Unit,
    appChips: List<AppChip>,
    onToggleApp: (String) -> Unit,
) {
    Column {
        PotoqSearchField(
            query = query,
            onQueryChange = onQuery,
            placeholder = stringResource(R.string.ad_search_hint),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 스크린샷류 앨범: 앱별 칩이 먼저(A-04).
            items(appChips, key = { "app:" + it.app }) { chip ->
                val on = chip.app in filter.screenshotApps
                ConditionChip("${chip.app} ${chip.count}", on, { onToggleApp(chip.app) }, onClear = if (on) ({ onToggleApp(chip.app) }) else null)
            }
            item {
                val labels = AlbumPeriod.entries.associateWith { stringResource(it.label) }
                MenuChip(
                    label = period?.let { labels.getValue(it) } ?: stringResource(R.string.ad_chip_period),
                    selected = period != null,
                    icon = PotoqIcons.Period,
                    options = AlbumPeriod.entries.map { labels.getValue(it) to { onPeriod(it) } },
                    onClear = { onPeriod(null) },
                )
            }
            item {
                val not = stringResource(R.string.ad_sent_not)
                val only = stringResource(R.string.ad_sent_only)
                MenuChip(
                    label = when (filter.sent) {
                        SentFilter.ANY -> stringResource(R.string.ad_chip_sent)
                        SentFilter.NOT_SENT -> not
                        SentFilter.SENT -> only
                    },
                    selected = filter.sent != SentFilter.ANY,
                    options = listOf(not to { onSent(SentFilter.NOT_SENT) }, only to { onSent(SentFilter.SENT) }),
                    onClear = { onSent(SentFilter.ANY) },
                )
            }
            item {
                val labels = MediaSource.entries.associateWith { stringResource(it.label) }
                val current = filter.sources.firstOrNull()
                MenuChip(
                    label = current?.let { labels.getValue(it) } ?: stringResource(R.string.ad_chip_source),
                    selected = current != null,
                    options = MediaSource.entries.map { labels.getValue(it) to { onSource(it) } },
                    onClear = { onSource(null) },
                )
            }
        }
    }
}

/** "추천"(A-08): 앨범과 비슷한, 아직 안 든 사진. 눌러 고르고 [고른 N장 넣기]. */
@Composable
private fun FillSuggestions(items: List<MediaItem>, onAdd: (Set<MediaRef>) -> Unit) {
    var picked by remember(items) { mutableStateOf(emptySet<MediaRef>()) }
    Column(Modifier.padding(top = 24.dp)) {
        SectionHeader(stringResource(R.string.ad_suggest))
        items.take(12).chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(bottom = 2.dp)) {
                row.forEach { item ->
                    val on = item.ref in picked
                    PhotoCellFrame(
                        state = PhotoCellState(selectionMode = true, selected = on),
                        modifier = Modifier.weight(1f).aspectRatio(1f).clickable(onClickLabel = null) {
                            picked = if (on) picked - item.ref else picked + item.ref
                        },
                    ) { MediaThumbnail(item.ref, Modifier.fillMaxSize()) }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        PotoqBigButton(
            stringResource(R.string.ad_suggest_add, PotoqFormat.photos(picked.size)),
            { onAdd(picked); picked = emptySet() },
            enabled = picked.isNotEmpty(),
            modifier = Modifier.padding(16.dp),
        )
    }
}

/** 누르면 고를 거리 메뉴가 펼쳐지는 조건 칩. 골라져 있으면 x 로 풀기. */
@Composable
private fun MenuChip(
    label: String,
    selected: Boolean,
    options: List<Pair<String, () -> Unit>>,
    onClear: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        ConditionChip(label, selected, { open = true }, icon = icon, dropdown = !selected, onClear = if (selected) onClear else null)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (text, pick) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { pick(); open = false })
            }
        }
    }
}

/** 앨범 안 검색 결과: 날짜 묶음 + 칸(SC-04 와 같은 형식). */
@Composable
private fun AlbumSearchResults(
    result: SearchResult,
    selection: MediaSelection,
    selectionMode: Boolean,
    onOpen: (MediaItem) -> Unit,
    onSelectionChange: (MediaSelection) -> Unit,
    onAddAll: () -> Unit,
) {
    if (result.isEmpty) {
        EmptyState(PotoqIcons.NoResults, stringResource(R.string.ad_no_results))
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        contentPadding = PaddingValues(bottom = 96.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        // 검색 머리글과 같은 숫자(S2-01 규칙): 첫 화면 결과만. 접힌 결과는 따로 세지 않는다(otherCount 는 접힌 줄이 숫자를 보일 때만).
        if (!selectionMode) fullSpan("meta") { CountRow(result.count, onAddAll) }
        result.groups.forEach { g ->
            val items = g.hits.map { it.item }
            val (lead, rest) = PotoqFormat.dayHeaderWithCount(g.dayKey, items.size)
            mediaHeader("g${g.dayKey}", lead, rest, if (selectionMode) selection.stateOf(items.map { it.ref }) else null) {
                onSelectionChange(selection.toggleAll(items))
            }
            mediaCells(items, "c", selection, selectionMode, onOpen, onSelectionChange)
        }
        if (result.others.isNotEmpty()) {
            val items = result.others.map { it.item }
            fullSpan("others_h", "header") { Spacer(Modifier.height(16.dp)) }
            mediaCells(items, "o", selection, selectionMode, onOpen, onSelectionChange)
        }
    }
}

private val AlbumPeriod.label: Int
    get() = when (this) {
        AlbumPeriod.THIS_MONTH -> R.string.ad_period_this_month
        AlbumPeriod.LAST_MONTH -> R.string.ad_period_last_month
        AlbumPeriod.THIS_YEAR -> R.string.ad_period_this_year
        AlbumPeriod.LAST_YEAR -> R.string.ad_period_last_year
    }

private val MediaSource.label: Int
    get() = when (this) {
        MediaSource.CAMERA -> R.string.ad_source_camera
        MediaSource.KAKAO -> R.string.ad_source_kakao
        MediaSource.SCREENSHOT -> R.string.ad_source_screenshot
        MediaSource.DOWNLOAD -> R.string.ad_source_download
        MediaSource.OTHER -> R.string.ad_source_other
    }
