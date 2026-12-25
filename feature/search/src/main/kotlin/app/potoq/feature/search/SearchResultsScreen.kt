package app.potoq.feature.search

import app.potoq.core.ui.grid.GridStep
import app.potoq.core.designsystem.PotoqTheme
import androidx.compose.runtime.mutableIntStateOf
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.potoq.core.designsystem.component.BarAction
import app.potoq.core.designsystem.component.ConditionChip
import app.potoq.core.designsystem.component.ConfirmSheet
import app.potoq.core.designsystem.component.EmptyState
import app.potoq.core.designsystem.component.MenuAction
import app.potoq.core.designsystem.component.MoreResultsRow
import app.potoq.core.designsystem.component.PeriodChip
import app.potoq.core.designsystem.component.PotoqSearchField
import app.potoq.core.designsystem.component.SelectionActionBar
import app.potoq.core.designsystem.component.SelectionTopBar
import app.potoq.core.designsystem.component.SheetPrimaryButton
import app.potoq.core.designsystem.component.TextSnippet
import app.potoq.core.designsystem.component.showWithAction
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.AlbumId
import app.potoq.core.model.KindChip
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.model.MediaSource
import app.potoq.core.model.SearchHit
import app.potoq.core.model.SearchQuery
import app.potoq.core.model.SearchSort
import app.potoq.core.model.SentFilter
import app.potoq.core.ui.R as UiR
import app.potoq.core.ui.common.HideAppBottomBar
import app.potoq.core.ui.common.LocalAppChrome
import app.potoq.core.ui.format.AlbumNames
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.grid.fullSpan
import app.potoq.core.ui.grid.mediaCells
import app.potoq.core.ui.grid.mediaHeader
import app.potoq.core.ui.grid.stateOf
import app.potoq.core.ui.grid.toggleAll
import app.potoq.core.ui.image.MediaImages
import app.potoq.core.ui.selection.SelectionEffects
import app.potoq.core.ui.permission.rememberManageMediaPrompt
import androidx.compose.material.icons.Icons
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.rounded.Refresh
import app.potoq.core.ui.status.StatusBanner
import app.potoq.core.ui.status.StatusBannerActions

data class SearchResultsNav(
    val back: () -> Unit,
    /** 화면에 보이는 결과 그대로(고정 목록) 뷰어로. 뷰어가 검색을 다시 돌리지 않게. */
    val openViewer: (List<MediaRef>, MediaRef) -> Unit,
    val openSimilar: (List<MediaRef>) -> Unit,
    val openCompare: (List<MediaRef>) -> Unit,
    val openAlbum: (AlbumId) -> Unit,
    val openAnalysisSettings: () -> Unit,
    /** 비교 보기에서 [남긴 사진 선택]으로 돌아온 값(MediaRefs.encode). */
    val compareResults: kotlinx.coroutines.flow.Flow<String> = kotlinx.coroutines.flow.emptyFlow(),
)

private enum class Sheet { PERIOD, KIND, SOURCE, ALBUM, SENT, SAVE }

/**
 * SC-04 검색 결과: 뒤로 + 검색창 / 조건 칩 줄 / "6장" + 분석 칩 + 정렬 + 앨범으로 저장 /
 * 날짜 묶음(3열 + 글자 미리보기) / "그 밖의 결과 N장" 접힘. 결과 없음은 아이콘 + 제목 + [조건 빼고 찾기].
 */
@Composable
fun SearchResultsScreen(initial: SearchQuery, nav: SearchResultsNav, viewModel: SearchResultsViewModel = hiltViewModel()) {
    LaunchedEffect(initial) { viewModel.start(initial) }
    LaunchedEffect(nav.compareResults) { nav.compareResults.collect { viewModel.selectRefs(app.potoq.core.model.MediaRefs.decode(it)) } }
    val query by viewModel.query.collectAsStateWithLifecycle()
    val text by viewModel.text.collectAsStateWithLifecycle()
    val result by viewModel.result.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val banner by viewModel.banner.collectAsStateWithLifecycle()
    val albums by viewModel.userAlbums.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val selectionMode by viewModel.selectionMode.collectAsStateWithLifecycle()
    val othersOpen by viewModel.othersOpen.collectAsStateWithLifecycle()
    val hasSnippets by viewModel.hasSnippets.collectAsStateWithLifecycle()
    val hasUpdate by viewModel.hasUpdate.collectAsStateWithLifecycle()
    val chrome = LocalAppChrome.current
    var sheet by rememberSaveable { mutableStateOf<Sheet?>(null) }
    var customPeriod by rememberSaveable { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    // 격자 열(S2-03): 기본 4열, 큰 화면 설정이면 3열. 핀치로 3/4/6열.
    val defaultColumns = PotoqTheme.dimens.defaultGridColumns
    var columns by rememberSaveable(defaultColumns) { mutableIntStateOf(defaultColumns) }
    val step = GridStep.from(columns, monthly = false)
    val periodWords = PeriodWord.entries.associateWith { stringResource(it.label) }

    HideAppBottomBar(selectionMode)
    BackHandler(enabled = selectionMode) { viewModel.clearSelection() }
    val manageMedia = rememberManageMediaPrompt()
    SelectionEffects(viewModel.selectionActions, onDone = viewModel::clearSelection, onTrashed = { manageMedia.onTrashed() })

    val savedFmt = stringResource(R.string.saved_album, "%s")
    val viewLabel = stringResource(R.string.view)
    LaunchedEffect(Unit) {
        viewModel.eventFlow.collect { e ->
            when (e) {
                is ResultsEvent.Saved -> if (chrome.snackbar.showWithAction(savedFmt.format(e.name), viewLabel)) nav.openAlbum(AlbumId.Stored(e.albumId))
            }
        }
    }

    val q = query ?: return
    // 정렬을 바꾸면 처음부터 본다(뷰어에서 돌아올 때는 자리 유지).
    var lastSort by rememberSaveable { mutableStateOf(q.sort) }
    LaunchedEffect(q.sort) {
        if (q.sort != lastSort) {
            lastSort = q.sort
            gridState.scrollToItem(0)
        }
    }
    val f = q.filter
    val r = result
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val hitOf = remember(r) { r?.let { res -> (res.groups.flatMap { it.hits } + res.others).associateBy { it.item.ref } } ?: emptyMap() }

    Column(Modifier.fillMaxSize()) {
        if (selectionMode) {
            SelectionTopBar(
                countText = PotoqFormat.photos(selection.count),
                sizeText = selection.totalBytes.takeIf { it > 0 }?.let(PotoqFormat::bytes),
                onClose = viewModel::clearSelection,
                onSelectAll = viewModel::selectAll,
            )
        } else {
            Row(Modifier.statusBarsPadding().heightIn(min = 64.dp).padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = nav.back, modifier = Modifier.padding(start = 4.dp)) {
                    Icon(PotoqIcons.Back, stringResource(app.potoq.core.designsystem.R.string.ds_back))
                }
                PotoqSearchField(
                    query = text,
                    onQueryChange = viewModel::setText,
                    placeholder = stringResource(R.string.search_placeholder),
                    onSearch = {
                        // 검색을 누르면 결과를 보도록 키보드를 내린다(B-m25).
                        keyboard?.hide()
                        focusManager.clearFocus()
                        viewModel.submit(it)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            // 조건 칩 줄. 큰 글씨(2B-13)에서는 가로 스크롤 대신 줄바꿈: 칩이 반쯤 잘린 채 끝나지 않게.
            val chips: List<@androidx.compose.runtime.Composable () -> Unit> = listOf(
                {
                    val period = f.period
                    if (period != null) {
                        PeriodChip(periodLabel(period, viewModel.search) { periodWords.getValue(it) }, onClear = { viewModel.setPeriod(null) })
                    } else {
                        ConditionChip(stringResource(R.string.chip_period), false, { sheet = Sheet.PERIOD }, dropdown = true)
                    }
                },
                {
                    ConditionChip(
                        multiLabel(f.kinds.sortedBy { it.ordinal }.map { stringResource(it.label) }, stringResource(R.string.chip_kind)),
                        f.kinds.isNotEmpty(), { sheet = Sheet.KIND }, dropdown = true, onClear = viewModel::clearKinds,
                    )
                },
                {
                    ConditionChip(
                        multiLabel(f.sources.sortedBy { it.ordinal }.map { stringResource(it.label) }, stringResource(R.string.chip_source)),
                        f.sources.isNotEmpty(), { sheet = Sheet.SOURCE }, dropdown = true, onClear = viewModel::clearSources,
                    )
                },
                {
                    val name = albums.firstOrNull { it.id == f.album }?.let { AlbumNames.of(it) }
                    ConditionChip(name ?: stringResource(R.string.chip_album), f.album != null, { sheet = Sheet.ALBUM }, dropdown = true, onClear = { viewModel.setAlbum(null) })
                },
                {
                    ConditionChip(
                        if (f.sent == SentFilter.ANY) stringResource(R.string.chip_sent) else stringResource(f.sent.label),
                        f.sent != SentFilter.ANY, { sheet = Sheet.SENT }, dropdown = true, onClear = { viewModel.setSent(SentFilter.ANY) },
                    )
                },
            )
            if (LocalDensity.current.fontScale > 1.15f) {
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) { chips.forEach { it() } }
            } else {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(chips.size) { chips[it]() }
                }
            }
        }

        // "81장 · 756장 분석 전"은 늘 자기 줄(화면 폭 전체), 그 아래 줄에 정렬 · 앨범으로 저장(B-m26 회귀, 2B-12).
        // 목록 밖에 고정(선택을 끝낸 뒤에도 스크롤에 밀려 사라지지 않게).
        if (!selectionMode && r != null && !r.isEmpty) {
            val coverage = status?.coverage ?: r.coverage
            val unanalyzed = if (r.semanticAvailable) (coverage.total - coverage.analyzed).coerceAtLeast(0) else 0
            ResultCountLine(r.count, unanalyzed, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp))
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 8.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 보는 동안 새로 맞는 사진이 생기면 자리를 바꾸지 않고 이 버튼만 보인다.
                if (hasUpdate) {
                    IconButton(onClick = viewModel::refresh) {
                        Icon(Icons.Rounded.Refresh, stringResource(R.string.refresh_results), tint = MaterialTheme.colorScheme.primary)
                    }
                }
                Spacer(Modifier.weight(1f))
                SortButton(q.sort, viewModel::setSort)
                // 큰 글씨(2B-13)에서도 글자를 남긴다: 아이콘을 빼고 두 줄까지 줄바꿈.
                TextButton(onClick = { sheet = Sheet.SAVE }) {
                    if (LocalDensity.current.fontScale <= 1.15f) Icon(PotoqIcons.SaveSearch, null, Modifier.padding(end = 4.dp))
                    Text(stringResource(R.string.save_album), maxLines = 2, textAlign = TextAlign.Center)
                }
            }
        }
        Box(Modifier.weight(1f)) {
            when {
                r == null -> Unit // 첫 방출 전(50ms): 빈 화면 그대로
                r.isEmpty -> {
                    val waiting = r.semanticAvailable && status?.analyzed == 0 && (status?.total ?: 0) > 0
                    Column {
                        banner?.let { ResultBanner(it, viewModel, nav) }
                        if (waiting) {
                            EmptyState(PotoqIcons.NoResults, stringResource(R.string.analysis_zero), actionLabel = stringResource(R.string.analyze_now), onAction = viewModel::analyzeNow)
                        } else {
                            EmptyState(
                                PotoqIcons.NoResults,
                                stringResource(R.string.no_results),
                                actionLabel = if (f.hasConditions()) stringResource(R.string.clear_conditions) else null,
                                onAction = viewModel::clearConditions,
                            )
                        }
                    }
                }
                else -> {
                    // 결과가 바뀔 때만 정렬한다(선택 토글마다 다시 그리는 격자 람다 밖, 리뷰 Minor 11).
                    val flat = remember(r) { flatByScore(r) }
                    val shown: List<MediaRef> = remember(r, flat, othersOpen) {
                        (flat?.map { it.item.ref } ?: r.groups.flatMap { g -> g.hits.map { it.item.ref } }) +
                            if (othersOpen) r.others.map { it.item.ref } else emptyList()
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(step.columns),
                        state = gridState,
                        horizontalArrangement = Arrangement.spacedBy(step.gap.dp),
                        verticalArrangement = Arrangement.spacedBy(step.gap.dp),
                        contentPadding = PaddingValues(bottom = 96.dp),
                        modifier = Modifier.fillMaxSize().pinchColumns({ step }) { next ->
                            columns = next.columns
                            viewModel.onGridStep(next.columns)
                        },
                    ) {
                        banner?.let { b -> fullSpan("banner") { ResultBanner(b, viewModel, nav) } }
                        // 6열은 칸이 좁아 글자 미리보기를 빼고 사진만.
                        val below: (@androidx.compose.runtime.Composable (MediaItem) -> Unit)? = if (hasSnippets && step.columns < 6) {
                            { item -> Snippet(hitOf[item.ref]) }
                        } else {
                            null
                        }
                        val sizePx = if (step.columns >= 6) MediaImages.SMALL else MediaImages.LARGE
                        if (flat != null) {
                            mediaCells(
                                flat.map { it.item }, "c", selection, selectionMode,
                                onOpen = { nav.openViewer(shown, it.ref) },
                                onSelectionChange = viewModel::setSelection,
                                sizePx = sizePx,
                                below = below,
                            )
                        } else r.groups.forEach { g ->
                            val items = g.hits.map { it.item }
                            val (lead, rest) = PotoqFormat.dayHeaderWithCount(g.dayKey, items.size)
                            mediaHeader("g${g.dayKey}", lead, rest, selection.stateOf(items.map { it.ref })) {
                                viewModel.setSelection(selection.toggleAll(items))
                            }
                            mediaCells(
                                items, "c", selection, selectionMode,
                                onOpen = { nav.openViewer(shown, it.ref) },
                                onSelectionChange = viewModel::setSelection,
                                sizePx = sizePx,
                                below = below,
                            )
                        }
                        if (r.others.isNotEmpty()) {
                            fullSpan("more") {
                                MoreResultsRow(
                                    stringResource(R.string.more_results, PotoqFormat.photos(r.otherCount)),
                                    viewModel::toggleOthers,
                                    Modifier.padding(16.dp),
                                )
                            }
                            if (othersOpen) {
                                mediaCells(
                                    r.others.map { it.item }, "o", selection, selectionMode,
                                    onOpen = { nav.openViewer(shown, it.ref) },
                                    onSelectionChange = viewModel::setSelection,
                                    sizePx = sizePx,
                                    below = below,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (selectionMode) {
            val n = selection.count
            val refs = selection.refs.toList()
            val sa = viewModel.selectionActions
            SelectionActionBar(
                actions = listOf(
                    BarAction(stringResource(UiR.string.sel_share), PotoqIcons.Share, { sa.share(refs) }, enabled = n > 0),
                    BarAction(stringResource(UiR.string.sel_basket), PotoqIcons.Basket, { sa.addToBasket(refs) }, enabled = n > 0),
                    BarAction(stringResource(UiR.string.sel_add_album), PotoqIcons.AddToAlbum, { sa.pickAlbum(refs) }, enabled = n > 0),
                    BarAction(stringResource(UiR.string.sel_delete), PotoqIcons.Delete, { sa.delete(refs) }, enabled = n > 0),
                ),
                overflow = listOf(
                    MenuAction(stringResource(UiR.string.sel_favorite), { sa.favorite(refs) }, PotoqIcons.FavoriteBorder, enabled = n > 0),
                    MenuAction(stringResource(UiR.string.sel_similar), { nav.openSimilar(refs.take(10)) }, PotoqIcons.Similar, enabled = n in 1..10),
                    MenuAction(stringResource(UiR.string.sel_compare), { nav.openCompare(refs) }, PotoqIcons.Compare, enabled = n in 2..4),
                    MenuAction(stringResource(UiR.string.sel_share_no_location), { sa.share(refs, stripLocation = true) }, PotoqIcons.LocationOff, enabled = n > 0),
                ),
            )
        }
    }

    when (sheet) {
        Sheet.PERIOD -> {
            val options: List<PeriodWord?> = PeriodWord.entries + null
            ConditionSheet(
                title = stringResource(R.string.chip_period),
                options = options,
                label = { if (it == null) stringResource(R.string.period_custom) else stringResource(it.label) },
                isChecked = { w -> w != null && f.period != null && viewModel.periodRange(w) == f.period },
                multi = false,
                onPick = { w -> if (w == null) customPeriod = true else viewModel.setPeriod(viewModel.periodRange(w)) },
                onDismiss = { sheet = null },
            )
        }
        Sheet.KIND -> ConditionSheet(
            stringResource(R.string.chip_kind), KindChip.entries.toList(), { stringResource(it.label) }, { it in f.kinds }, true,
            viewModel::toggleKind, { sheet = null },
        )
        Sheet.SOURCE -> ConditionSheet(
            stringResource(R.string.chip_source), MediaSource.entries.toList(), { stringResource(it.label) }, { it in f.sources }, true,
            viewModel::toggleSource, { sheet = null },
        )
        Sheet.ALBUM -> ConditionSheet(
            stringResource(R.string.chip_album), listOf(null) + albums, { a -> a?.let { AlbumNames.of(it) } ?: stringResource(R.string.album_any) },
            { a -> a?.id == f.album }, false, { a -> viewModel.setAlbum(a?.id) }, { sheet = null },
        )
        Sheet.SENT -> ConditionSheet(
            stringResource(R.string.chip_sent), SentFilter.entries.toList(), { stringResource(it.label) }, { it == f.sent }, false,
            viewModel::setSent, { sheet = null },
        )
        Sheet.SAVE -> SaveSheet(
            initialName = q.text.ifBlank { describe(q.copy(text = ""), viewModel.search) },
            summary = describe(q.copy(text = ""), viewModel.search).ifBlank { null },
            periodChoice = viewModel.relativeWord()?.let { w -> f.period?.let { rangeLabel(it) } to stringResource(w.label) }
                ?.let { (fixed, rel) -> fixed?.let { listOf(it, rel) } },
            onSave = { name, relative -> sheet = null; viewModel.saveAsAlbum(name, relative) },
            onDismiss = { sheet = null },
        )
        null -> Unit
    }
    if (customPeriod) {
        PeriodRangeDialog(onPick = { customPeriod = false; viewModel.setPeriod(it) }, onDismiss = { customPeriod = false })
    }
}

private fun multiLabel(labels: List<String>, empty: String): String = when (labels.size) {
    0 -> empty
    1 -> labels[0]
    else -> "${labels[0]} +${labels.size - 1}"
}

@Composable
private fun Snippet(hit: SearchHit?) {
    val s = hit?.snippet
    TextSnippet(s?.text, s?.highlights.orEmpty(), Modifier.fillMaxWidth())
}

@Composable
private fun ResultBanner(kind: app.potoq.core.ui.status.StatusBannerKind, viewModel: SearchResultsViewModel, nav: SearchResultsNav) {
    StatusBanner(
        kind,
        StatusBannerActions(onOpen = nav.openAnalysisSettings, onDownload = viewModel::startDownload, onRetry = viewModel::startDownload),
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        prefix = stringResource(R.string.search_semantic),
    )
}

@Composable
private fun SortButton(sort: SearchSort, onSort: (SearchSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Icon(PotoqIcons.Sort, null, Modifier.padding(end = 4.dp))
            Text(stringResource(if (sort == SearchSort.RELEVANCE) R.string.sort_relevance else R.string.sort_date), maxLines = 2, textAlign = TextAlign.Center)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SearchSort.entries.forEach { s ->
                DropdownMenuItem(
                    text = { Text(stringResource(if (s == SearchSort.RELEVANCE) R.string.sort_relevance else R.string.sort_date)) },
                    leadingIcon = if (s == sort) ({ Icon(PotoqIcons.Check, null) }) else null,
                    onClick = { open = false; onSort(s) },
                )
            }
        }
    }
}

/** 앨범으로 저장 시트: 이름(기본값 = 검색어) + 조건 요약 + [저장]. */
@Composable
private fun SaveSheet(
    initialName: String,
    summary: String?,
    periodChoice: List<String>?,
    onSave: (name: String, relative: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var relative by rememberSaveable { mutableStateOf(true) }
    ConfirmSheet(
        title = stringResource(R.string.save_album),
        subtitle = summary,
        onDismissRequest = onDismiss,
        body = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(60) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            )
            // 기간 저장 방식: [11월] 고정 / [지난달] 매번 새로. 글자 자체가 차이를 보여준다.
            if (periodChoice != null) {
                app.potoq.core.designsystem.component.SegmentedToggle(
                    options = periodChoice,
                    selectedIndex = if (relative) 1 else 0,
                    onSelect = { relative = it == 1 },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
            }
        },
        actions = { SheetPrimaryButton(stringResource(R.string.save), { onSave(name.trim(), periodChoice != null && relative) }, enabled = name.isNotBlank()) },
    )
}

internal const val COUNT_TAG = "results.count"
internal const val UNANALYZED_TAG = "results.unanalyzed"

/**
 * 2B-12(SC-04 #3, DS 9.3): "2장 · 756장 분석 전". 둘째 조각은 전체 − 분석한 수, 0이면 통째로 없다.
 * 두 조각 모두 줄바꿈 없음 → 큰 글씨에서는 점 앞에서만 다음 줄로 간다(숫자 안에서 끊기지 않음). 자리는 늘 화면 폭 전체.
 */
@Composable
internal fun ResultCountLine(count: Int, unanalyzed: Int, modifier: Modifier = Modifier) {
    FlowRow(modifier, itemVerticalAlignment = Alignment.CenterVertically) {
        Text(PotoqFormat.photos(count), style = MaterialTheme.typography.titleSmall, softWrap = false, modifier = Modifier.testTag(COUNT_TAG))
        if (unanalyzed > 0) {
            Text(
                stringResource(R.string.results_unanalyzed, PotoqFormat.photos(unanalyzed)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                softWrap = false,
                modifier = Modifier.padding(start = 4.dp).testTag(UNANALYZED_TAG),
            )
        }
    }
}
