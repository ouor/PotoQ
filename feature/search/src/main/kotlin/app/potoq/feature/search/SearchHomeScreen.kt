package app.potoq.feature.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.clickable
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.potoq.core.designsystem.component.AlbumMark
import app.potoq.core.designsystem.component.AlbumTile
import app.potoq.core.designsystem.component.PeriodChip
import app.potoq.core.designsystem.component.PotoqSearchField
import app.potoq.core.designsystem.component.PotoqTopBar
import app.potoq.core.designsystem.component.QuickChip
import app.potoq.core.designsystem.component.SectionHeader
import app.potoq.core.designsystem.icon.PotoqIcons
import app.potoq.core.model.AlbumId
import app.potoq.core.model.KindChip
import app.potoq.core.model.SearchQuery
import app.potoq.core.ui.format.AlbumNames
import app.potoq.core.ui.format.PotoqFormat
import app.potoq.core.ui.image.MediaThumbnail
import app.potoq.core.ui.status.StatusBanner
import app.potoq.core.ui.status.StatusBannerActions

/** 찾기 탭 밖으로 나가는 길. */
data class SearchNav(
    val openResults: (SearchQuery) -> Unit,
    val openAlbum: (AlbumId) -> Unit,
    val openAlbumsTab: () -> Unit,
    val openAnalysisSettings: () -> Unit,
    /** 찾기 탭을 다시 눌렀거나 다른 화면이 찾기 탭으로 보냈을 때(Navigator.tabSignals) → 검색창 포커스. */
    val focusSignals: kotlinx.coroutines.flow.Flow<Unit> = kotlinx.coroutines.flow.emptyFlow(),
)

/**
 * SC-03 찾기 탭: 상단 "찾기" + 분석 칩 / 검색창 / 빠른 칩 / 최근 검색(없으면 예시 칩) / 저장한 검색.
 * 검색창에 포커스가 있으면 최근 검색만 남긴다. 사용법·기능 설명 문구 없음.
 */
@Composable
fun SearchHomeScreen(nav: SearchNav, viewModel: SearchHomeViewModel = hiltViewModel()) {
    val history by viewModel.history.collectAsStateWithLifecycle()
    val features by viewModel.featureState.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val banner by viewModel.banner.collectAsStateWithLifecycle()
    val access by viewModel.access.collectAsStateWithLifecycle()
    val smart by viewModel.smartAlbums.collectAsStateWithLifecycle()
    val text by viewModel.text.collectAsStateWithLifecycle()
    val parsed by viewModel.parsed.collectAsStateWithLifecycle()
    val saveHistory by viewModel.saveHistory.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(nav.focusSignals) { nav.focusSignals.collect { runCatching { focus.requestFocus() } } }
    var focused by remember { mutableStateOf(false) }
    val semantic = viewModel.semanticReady(features)
    val categories = viewModel.categoriesReady(features)

    fun run(query: SearchQuery?) {
        query ?: return
        viewModel.record(query)
        keyboard?.hide()
        focusManager.clearFocus()
        nav.openResults(query)
    }

    val voice = rememberVoiceInput { spoken -> run(viewModel.buildQuery(spoken)) }
    BackHandler(enabled = focused) { focusManager.clearFocus() }
    val periodWords = PeriodWord.entries.associateWith { stringResource(it.label) }

    Column(Modifier.fillMaxSize()) {
        PotoqTopBar(
            // 분석 진행은 사진 탭 배너와 설정에만(S2-26).
            title = stringResource(R.string.search_title),
            actions = { SearchHomeMenu(saveHistory, viewModel::setSaveHistory) },
        )
        if (access == app.potoq.core.model.AccessLevel.NONE) {
            NoMediaAccess(viewModel::refreshPermission)
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 112.dp)) {
            if (access == app.potoq.core.model.AccessLevel.PARTIAL) {
                item(key = "access") {
                    PartialMediaAccessCard(status?.total ?: 0, viewModel::refreshPermission, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp))
                }
            }
            banner?.let { kind ->
                item(key = "banner") {
                    StatusBanner(
                        kind,
                        StatusBannerActions(
                            onOpen = nav.openAnalysisSettings,
                            onDownload = viewModel::startDownload,
                            onRetry = viewModel::startDownload,
                            onAnalyzeNow = viewModel::analyzeNow,
                        ),
                        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                        prefix = stringResource(R.string.search_semantic),
                    )
                }
            }
            item(key = "field") {
                PotoqSearchField(
                    query = text,
                    onQueryChange = viewModel::setText,
                    placeholder = stringResource(if (semantic) R.string.search_placeholder else R.string.search_placeholder_preparing),
                    height = 56.dp,
                    onSearch = { run(viewModel.buildQuery(it)) },
                    onMic = voice,
                    focusRequester = focus,
                    modifier = Modifier.padding(horizontal = 16.dp).onFocusChanged { focused = it.hasFocus },
                )
            }
            parsed?.period?.let { period ->
                item(key = "period") {
                    Column(Modifier.padding(start = 16.dp, top = 8.dp)) {
                        PeriodChip(periodLabel(period.range, viewModel.search) { periodWords.getValue(it) }, onClear = viewModel::dropPeriod)
                    }
                }
            }
            if (!focused) {
                item(key = "quick") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item { QuickChip(stringResource(R.string.quick_receipt), PotoqIcons.Receipt, { run(viewModel.kindQuery(KindChip.RECEIPT_DOCUMENT)) }, enabled = categories) }
                        item { QuickChip(stringResource(R.string.quick_screenshot), PotoqIcons.Screenshot, { run(viewModel.kindQuery(KindChip.SCREENSHOT)) }) }
                        item { QuickChip(stringResource(R.string.quick_video), PotoqIcons.Video, { run(viewModel.kindQuery(KindChip.VIDEO)) }) }
                        item { QuickChip(stringResource(R.string.quick_last_month), PotoqIcons.Period, { run(viewModel.periodQuery(PeriodWord.LAST_MONTH)) }) }
                        item { QuickChip(stringResource(R.string.quick_favorite), PotoqIcons.FavoriteBorder, { nav.openAlbum(AlbumId.Basic(app.potoq.core.model.BasicAlbum.FAVORITES)) }) }
                    }
                }
            }
            val entries = history
            if (entries != null && entries.isNotEmpty()) {
                item(key = "recent_h") {
                    SectionHeader(
                        stringResource(R.string.search_recent),
                        actionLabel = stringResource(R.string.search_clear_all),
                        onAction = { viewModel.deleteHistory(null) },
                    )
                }
                items(entries, key = { "h${it.id}" }) { entry ->
                    val label = describe(entry.query, viewModel.search)
                    ListItem(
                        modifier = Modifier.clickable { run(entry.query) },
                        headlineContent = { Text(label, maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
                        leadingContent = { Icon(PotoqIcons.History, null) },
                        trailingContent = {
                            IconButton(onClick = { viewModel.deleteHistory(entry.id) }) {
                                Icon(PotoqIcons.Close, stringResource(R.string.search_delete_history, label))
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            } else if (entries != null && !focused) {
                item(key = "examples") {
                    FlowRow(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(R.string.example_1, R.string.example_2, R.string.example_3, R.string.example_4).forEach { res ->
                            val word = stringResource(res)
                            QuickChip(word, PotoqIcons.Search, { run(viewModel.buildQuery(word)) })
                        }
                    }
                }
            }
            if (!focused && smart.isNotEmpty()) {
                item(key = "saved_h") {
                    SectionHeader(stringResource(R.string.search_saved), actionLabel = stringResource(R.string.search_see_all), onAction = nav.openAlbumsTab)
                }
                item(key = "saved") {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(smart, key = { it.id.encode() }) { album ->
                            AlbumTile(
                                name = AlbumNames.of(album),
                                count = PotoqFormat.photos(album.count),
                                onClick = { nav.openAlbum(album.id) },
                                mark = AlbumMark.SAVED_SEARCH,
                                width = 112.dp,
                            ) { album.cover?.let { MediaThumbnail(it) } }
                        }
                    }
                }
            }
        }
    }
}

/** 더보기(SC-03): 최근 검색 끄기 / 켜기. */
@Composable
private fun SearchHomeMenu(saveHistory: Boolean, onSet: (Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        app.potoq.core.designsystem.component.TopBarIcon(PotoqIcons.More, stringResource(R.string.search_more), { open = true })
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(stringResource(if (saveHistory) R.string.search_history_off else R.string.search_history_on)) },
                leadingIcon = { Icon(PotoqIcons.History, null) },
                onClick = {
                    open = false
                    onSet(!saveHistory)
                },
            )
        }
    }
}
