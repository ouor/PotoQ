package app.potoq.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.potoq.core.domain.AlbumRepository
import app.potoq.core.domain.AnalysisRepository
import app.potoq.core.domain.BasketRepository
import app.potoq.core.domain.MediaActions
import app.potoq.core.domain.ModelRepository
import app.potoq.core.domain.SearchRepository
import app.potoq.core.domain.usecase.ShareUseCase
import app.potoq.core.domain.usecase.TrashWithWarningsUseCase
import app.potoq.core.model.AlbumId
import app.potoq.core.model.AlbumSummary
import app.potoq.core.model.AnalysisStatus
import app.potoq.core.model.DateRange
import app.potoq.core.model.KindChip
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaSource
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
    basket: BasketRepository,
    actions: MediaActions,
    trashWithWarnings: TrashWithWarningsUseCase,
    share: ShareUseCase,
) : ViewModel() {

    val selectionActions = SelectionActions(basket, actions, albums, trashWithWarnings, share).also { it.attach(viewModelScope) }

    private val _query = MutableStateFlow<SearchQuery?>(null)
    val query: StateFlow<SearchQuery?> = _query

    /** 검색창 글자(편집 중). */
    private val _text = MutableStateFlow("")
    val text: StateFlow<String> = _text

    val result: StateFlow<SearchResult?> = _query.filterNotNull().flatMapLatest { search.search(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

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
        events.send(ResultsEvent.Saved(name, id))
    }

    val hasSnippets: StateFlow<Boolean> = combine(result, _othersOpen) { r, open ->
        r != null && (r.groups.any { g -> g.hits.any { it.snippet != null } } || (open && r.others.any { it.snippet != null }))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
}
