package app.potoq.feature.search

import app.potoq.core.common.diag.UsageLog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.potoq.core.domain.AlbumRepository
import app.potoq.core.domain.AnalysisRepository
import app.potoq.core.domain.ModelRepository
import app.potoq.core.domain.SearchRepository
import app.potoq.core.model.AlbumId
import app.potoq.core.model.AlbumSummary
import app.potoq.core.model.AnalysisStatus
import app.potoq.core.model.DateRange
import app.potoq.core.model.KindChip
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaSource
import app.potoq.core.model.MediaRef
import app.potoq.core.model.SearchPhase
import app.potoq.core.model.SearchQuery
import app.potoq.core.model.SearchResult
import app.potoq.core.model.SearchSort
import app.potoq.core.model.SentFilter
import app.potoq.core.ui.grid.MediaSelection
import app.potoq.core.ui.selection.SelectionActions
import app.potoq.core.ui.status.StatusBannerKind
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface ResultsEvent {
    data class Saved(val name: String, val albumId: Long) : ResultsEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SearchResultsViewModel @Inject constructor(
    val search: SearchRepository,
    private val analysis: AnalysisRepository,
    private val models: ModelRepository,
    albums: AlbumRepository,
    val selectionActions: SelectionActions,
    private val usage: UsageLog,
) : ViewModel() {

    init {
        usage.screen("SearchResults")
    }

    init {
        selectionActions.attach(viewModelScope)
    }

    private val _query = MutableStateFlow<SearchQuery?>(null)
    val query: StateFlow<SearchQuery?> = _query

    /** 검색창 글자(편집 중). */
    private val _text = MutableStateFlow("")
    val text: StateFlow<String> = _text

    /**
     * 보고 있는 동안 순서가 바뀌지 않는 결과. 첫 COMPLETE 를 기준([base])으로 고정하고,
     * 그 뒤 방출에서는 빠진 사진(지움)만 반영한다(되돌리기로 돌아오면 다시 보인다).
     * 새로 맞는 사진이 생기면 [hasUpdate] 만 켜고, [refresh] 나 질의·조건 변경 때 바꾼다.
     * 뷰어에 다녀와 다시 구독될 때 오는 PARTIAL 은 기준이 있으면 무시한다.
     */
    private val _base = MutableStateFlow<SearchResult?>(null)
    private var queryStartedAt = System.currentTimeMillis()
    private var loggedQuery: SearchQuery? = null
    private val latest = MutableStateFlow<SearchResult?>(null)

    val result: StateFlow<SearchResult?> = combine(_query.filterNotNull().flatMapLatest { q ->
        search.search(q).onEach { r ->
            latest.value = r
            val b = _base.value
            if (b == null || b.query != r.query || b.phase != SearchPhase.COMPLETE) {
                _base.value = r
                if (r.phase == SearchPhase.COMPLETE && loggedQuery != r.query) {
                    loggedQuery = r.query
                    // 질의당 한 번: 검색어(디버그 저장소만)·결과 수·첫 COMPLETE 까지 시간.
                    usage.search(
                        kind = if (r.query.text.isBlank()) "filter" else if (r.semanticAvailable) "semantic" else "text_only",
                        query = r.query.text,
                        results = r.count, // S2-01: 보이는 결과 수(접힌 결과 제외)
                        ms = System.currentTimeMillis() - queryStartedAt,
                    )
                }
            }
        }
    }, _base, latest) { _, b, l -> if (b == null) null else stabilize(b, l) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 기준 뒤로 새로 맞는 사진이 생겼다(위치를 바꾸지 않으려고 아직 안 넣음). */
    val hasUpdate: StateFlow<Boolean> = combine(_base, latest) { b, l ->
        b != null && l != null && b.phase == SearchPhase.COMPLETE && l.phase == SearchPhase.COMPLETE && l.query == b.query &&
            (l.refs() - b.refs()).isNotEmpty()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** 새 결과로 바꾼다(사용자가 직접 누를 때만). */
    fun refresh() {
        latest.value?.let {
            _base.value = it
            usage.action("search_refresh")
        }
    }

    val status: StateFlow<AnalysisStatus?> = analysis.status()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val banner: StateFlow<StatusBannerKind?> = models.state().map { StatusBannerKind.from(it, null, null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val userAlbums: StateFlow<List<AlbumSummary>> = albums.albums().map { it.userAlbums + it.smartAlbums + it.folders }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _selection = MutableStateFlow(MediaSelection.EMPTY)
    val selection: StateFlow<MediaSelection> = _selection
    private val _selectionMode = MutableStateFlow(false)
    val selectionMode: StateFlow<Boolean> = _selectionMode

    private val _othersOpen = MutableStateFlow(false)
    val othersOpen: StateFlow<Boolean> = _othersOpen

    private val events = Channel<ResultsEvent>(Channel.BUFFERED)
    val eventFlow: Flow<ResultsEvent> = events.receiveAsFlow()

    /** 화면 키로 처음 한 번. */
    fun start(initial: SearchQuery) {
        if (_query.value != null) return
        val q = normalize(initial)
        queryStartedAt = System.currentTimeMillis()
        _query.value = q
        _text.value = q.text
    }

    /**
     * 화면에서 다루기 쉬운 모양으로: 상대 기간은 오늘 기준 범위로 펼치고(칩·시트가 범위로 동작),
     * 조건 없이 글자만 있는 기록("지난달 영수증")은 다시 해석해 기간 칩으로 뺀다.
     */
    private fun normalize(q: SearchQuery): SearchQuery {
        q.relativePeriod?.let { preset ->
            val range = PeriodWord.entries.firstOrNull { it.preset(search) == preset }?.range(search)
            if (range != null) return q.copy(filter = q.filter.copy(period = range), relativePeriod = null)
        }
        if (q.filter.period == null && q.relativePeriod == null && q.text.isNotBlank()) {
            val p = search.parse(q.text)
            if (p.period != null) return q.copy(text = p.remainingText, filter = q.filter.copy(period = p.period!!.range))
        }
        return q
    }

    fun setText(value: String) {
        _text.value = value
    }

    /** 검색창 제출: 기간 말이 있으면 기간 조건으로 바꾼다. 나머지 조건은 유지. */
    fun submit(raw: String) {
        val current = _query.value ?: return
        val p = search.parse(raw)
        val next = current.copy(text = p.remainingText, filter = current.filter.copy(period = p.period?.range ?: current.filter.period))
        _text.value = p.remainingText
        apply(next)
    }

    private fun apply(next: SearchQuery) {
        if (next == _query.value) return
        // 2B-22: 새 결과가 올 때까지 직전 결과를 그대로 둔다(빈 화면 프레임 없음). 첫 방출이 오면 질의가 달라 기준이 바뀐다.
        queryStartedAt = System.currentTimeMillis()
        usage.action("search_change")
        _query.value = next
        _othersOpen.value = false
        clearSelection()
        viewModelScope.launch { search.recordHistory(next) }
    }

    private fun updateFilter(transform: (app.potoq.core.model.MediaFilter) -> app.potoq.core.model.MediaFilter) {
        val q = _query.value ?: return
        apply(q.copy(filter = transform(q.filter)))
    }

    fun setPeriod(range: DateRange?) = updateFilter { it.copy(period = range) }
    fun toggleKind(kind: KindChip) = updateFilter { f -> f.copy(kinds = if (kind in f.kinds) f.kinds - kind else f.kinds + kind) }
    fun toggleSource(source: MediaSource) = updateFilter { f -> f.copy(sources = if (source in f.sources) f.sources - source else f.sources + source) }
    fun setAlbum(album: AlbumId?) = updateFilter { it.copy(album = album) }
    fun setSent(sent: SentFilter) = updateFilter { it.copy(sent = sent) }
    fun clearKinds() = updateFilter { it.copy(kinds = emptySet()) }
    fun clearSources() = updateFilter { it.copy(sources = emptySet()) }
    fun clearConditions() = updateFilter { DefaultFilter }

    fun setSort(sort: SearchSort) {
        val q = _query.value ?: return
        apply(q.copy(sort = sort))
    }

    fun periodRange(word: PeriodWord): DateRange? = word.range(search)

    fun toggleOthers() = _othersOpen.update { !it }

    fun setSelection(selection: MediaSelection) {
        _selection.value = selection
        _selectionMode.value = !selection.isEmpty
    }

    fun clearSelection() {
        _selection.value = MediaSelection.EMPTY
        _selectionMode.value = false
    }

    fun selectAll() {
        val r = result.value ?: return
        val all: List<MediaItem> = r.groups.flatMap { g -> g.hits.map { it.item } } + if (_othersOpen.value) r.others.map { it.item } else emptyList()
        _selection.value = _selection.value.plus(all)
        _selectionMode.value = true
    }

    /** 비교 보기에서 고른 남김으로 선택을 바꾼다. */
    fun selectRefs(refs: List<app.potoq.core.model.MediaRef>) {
        val r = result.value ?: return
        val keep = refs.toSet()
        val items = (r.groups.flatMap { g -> g.hits.map { it.item } } + r.others.map { it.item }).filter { it.ref in keep }
        setSelection(MediaSelection.EMPTY.plus(items))
    }

    fun analyzeNow() = viewModelScope.launch { analysis.analyzeAllNow() }

    /** 핀치로 열을 바꿨을 때(S2-03). 기록만 한다(사진 탭 설정과는 따로). */
    fun onGridStep(columns: Int) = usage.action("search_grid_$columns")
    fun startDownload() = viewModelScope.launch { models.start(allowMetered = true) }

    /** 지금 기간이 "지난달"처럼 매번 바뀔 수 있는 기간이면 그 단어. */
    fun relativeWord(): PeriodWord? {
        val range = _query.value?.filter?.period ?: return null
        return PeriodWord.entries.firstOrNull { it.range(search) == range && it.preset(search) != null }
    }

    /** [relative] 면 기간을 상대 기간으로 바꿔 저장(앨범이 매번 그 기간으로 갱신). */
    fun saveAsAlbum(name: String, relative: Boolean = false) = viewModelScope.launch {
        val cur = _query.value ?: return@launch
        val preset = if (relative) relativeWord()?.preset(search) else null
        val q = if (preset != null) cur.copy(filter = cur.filter.copy(period = null), relativePeriod = preset) else cur
        val id = search.saveAsAlbum(q, name)
        usage.action(if (preset != null) "save_search_album_relative" else "save_search_album")
        events.send(ResultsEvent.Saved(name, id))
    }

    val hasSnippets: StateFlow<Boolean> = combine(result, _othersOpen) { r, open ->
        r != null && (r.groups.any { g -> g.hits.any { it.snippet != null } } || (open && r.others.any { it.snippet != null }))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
}

private fun SearchResult.refs(): Set<MediaRef> = buildSet {
    groups.forEach { g -> g.hits.forEach { add(it.item.ref) } }
    others.forEach { add(it.item.ref) }
}

/**
 * [base] 의 순서·묶음을 그대로 두고, [latest](COMPLETE)에 없는 사진만 뺀다. 사진 정보(즐겨찾기 등)는 최신 것으로.
 * [latest] 가 없거나 PARTIAL 이거나 다른 질의면 [base] 그대로.
 */
internal fun stabilize(base: SearchResult, latest: SearchResult?): SearchResult {
    if (latest == null || latest === base || latest.phase != SearchPhase.COMPLETE || latest.query != base.query) return base
    val now = HashMap<MediaRef, app.potoq.core.model.SearchHit>()
    latest.groups.forEach { g -> g.hits.forEach { now[it.item.ref] = it } }
    latest.others.forEach { now[it.item.ref] = it }
    fun keep(h: app.potoq.core.model.SearchHit) = now[h.item.ref]?.let { h.copy(item = it.item, snippet = it.snippet ?: h.snippet) }
    val others = base.others.mapNotNull(::keep)
    return base.copy(
        groups = base.groups.mapNotNull { g -> g.hits.mapNotNull(::keep).takeIf { it.isNotEmpty() }?.let { g.copy(hits = it) } },
        others = others,
        // 접힌 결과 장수(S2-01): 지워진 만큼만 뺀다(목록은 잘려 있을 수 있다).
        otherCount = (base.otherCount - (base.others.size - others.size)).coerceAtLeast(others.size),
        coverage = latest.coverage,
        semanticAvailable = latest.semanticAvailable,
    )
}
