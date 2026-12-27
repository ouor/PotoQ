package app.potoq.feature.albums

import app.potoq.core.common.diag.UsageLog
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.FlowPreview
import app.potoq.core.model.MediaItem
import app.potoq.core.model.AppChip
import app.potoq.core.model.MediaSource
import app.potoq.core.model.SentFilter
import app.potoq.core.model.SearchResult
import app.potoq.core.model.SearchQuery
import app.potoq.core.domain.SearchRepository
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import app.potoq.core.domain.AlbumRepository
import app.potoq.core.domain.BasketRepository
import app.potoq.core.domain.LibraryRepository
import app.potoq.core.domain.MediaActions
import app.potoq.core.model.AlbumId
import app.potoq.core.model.AlbumSummary
import app.potoq.core.model.AlbumType
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaSurface
import app.potoq.core.model.MediaRef
import app.potoq.core.model.TimelineLayout
import app.potoq.core.model.TimelineRow
import app.potoq.core.ui.selection.SelectionActions
import app.potoq.core.ui.grid.MediaSelection
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface AlbumEvent {
    data class Removed(val refs: List<MediaRef>) : AlbumEvent
}

/** SC-08 앨범 상세. 화면 키의 [AlbumId] 문자열로 [init]. */
@HiltViewModel
class AlbumDetailViewModel @Inject constructor(
    private val albums: AlbumRepository,
    private val basket: BasketRepository,
    private val actions: MediaActions,
    private val library: LibraryRepository,
    private val search: SearchRepository,
    /** 선택 동작 공통 흐름(지우기 전 경고·시스템 확인·되돌리기). 성공은 Done 하나뿐. */
    val actionsFlow: SelectionActions,
    /** 사용 기록(ADR-0012, 디버그만). SelectionActions 가 남기는 공통 동작은 여기서 다시 남기지 않는다. */
    private val usageLog: UsageLog,
) : ViewModel() {
    init {
        actionsFlow.attach(viewModelScope)
    }

    private val id = MutableStateFlow<AlbumId?>(null)

    /** 조건 칩(기간·보냄·출처). 앨범 자체는 [id] 로 따로 준다. */
    private val _filter = MutableStateFlow(AlbumNoConditions)
    val filter: StateFlow<MediaFilter> = _filter
    private val _period = MutableStateFlow<AlbumPeriod?>(null)
    val period: StateFlow<AlbumPeriod?> = _period

    /** 앨범 안 검색어. 비어 있지 않으면 그리드 대신 검색 결과(SC-04 형식). */
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query

    val album: StateFlow<AlbumSummary?> = id.filterNotNull().flatMapLatest { albums.album(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val layout: StateFlow<TimelineLayout?> = combine(id.filterNotNull(), _filter) { a, f -> a to f }
        .flatMapLatest { (a, f) -> albums.layout(a, f) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val rows: Flow<PagingData<TimelineRow>> = combine(id.filterNotNull(), _filter) { a, f -> a to f }
        .flatMapLatest { (a, f) -> albums.items(a, f) }.cachedIn(viewModelScope)

    @OptIn(FlowPreview::class)
    val results: StateFlow<SearchResult?> = combine(id.filterNotNull(), _query.debounce(250), _filter) { a, q, f -> Triple(a, q.trim(), f) }
        .flatMapLatest { (a, q, f) ->
            if (q.isEmpty()) flowOf(null) else search.search(SearchQuery(text = q, filter = f.copy(album = a, surface = MediaSurface.SEARCH)))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setQuery(text: String) { _query.value = text }

    fun setPeriod(p: AlbumPeriod?) {
        _period.value = p
        _filter.value = _filter.value.copy(period = p?.range())
    }

    fun setSent(sent: SentFilter) { _filter.value = _filter.value.copy(sent = sent) }

    fun setSource(source: MediaSource?) { _filter.value = _filter.value.copy(sources = setOfNotNull(source)) }

    /** 스크린샷류 앨범의 앱별 칩(A-04). 다른 앨범은 빈 목록. */
    val appChips: StateFlow<List<AppChip>> = id.filterNotNull().flatMapLatest { albums.appChips(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun toggleApp(app: String) {
        val apps = _filter.value.screenshotApps
        _filter.value = _filter.value.copy(screenshotApps = if (app in apps) apps - app else apps + app)
    }

    /** "더 넣기" 추천(A-08): 내 앨범·장소 앨범만. 분석 전이면 빈 목록 → 섹션을 그리지 않는다. */
    val fillSuggestions: StateFlow<List<MediaItem>> = album.flatMapLatest { a ->
        val stored = a?.storedId()
        if (a != null && stored != null && (a.type == AlbumType.USER || a.type == AlbumType.PLACE)) albums.fillSuggestions(stored) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun addSuggestions(refs: Collection<MediaRef>) = viewModelScope.launch {
        val stored = album.value?.storedId() ?: return@launch
        if (refs.isNotEmpty()) {
            albums.add(stored, refs.toList())
            usageLog.action("album_suggest_add", refs.size)
        }
    }

    /** 자동 앨범(검색 저장)의 질의(A-05). 자동 앨범이 아니면 null. */
    val smartQuery: StateFlow<SearchQuery?> = album.mapLatest { a ->
        if (a?.type == AlbumType.SMART) a.storedId()?.let { albums.smartQuery(it) } else null
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun updateSmartText(text: String) = viewModelScope.launch {
        val stored = album.value?.storedId() ?: return@launch
        val q = smartQuery.value ?: return@launch
        albums.updateSmartQuery(stored, q.copy(text = text.trim()))
        usageLog.action("album_smart_edit")
    }

    private val _selection = MutableStateFlow(MediaSelection.EMPTY)
    val selection: StateFlow<MediaSelection> = _selection
    val selectionBytes: StateFlow<Long> = _selection.mapLatest { if (it.isEmpty) 0L else library.totalBytes(it.refs) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)
    private val _selectionMode = MutableStateFlow(false)
    val selectionMode: StateFlow<Boolean> = _selectionMode

    private val events = Channel<AlbumEvent>(Channel.BUFFERED)
    val eventFlow: Flow<AlbumEvent> = events.receiveAsFlow()

    fun init(encoded: String) {
        if (id.value == null) {
            id.value = AlbumId.decode(encoded)
            usageLog.screen("album_detail")
        }
    }

    fun setSelection(s: MediaSelection) {
        _selection.value = s
        _selectionMode.value = !s.isEmpty
    }

    fun startSelection() { _selectionMode.value = true }

    fun clearSelection() {
        _selection.value = MediaSelection.EMPTY
        _selectionMode.value = false
    }

    /** 날짜 머리글 원: 그날 앨범 사진이 다 골라져 있으면 풀고, 아니면 전부 고른다(L-04). */
    fun toggleDay(dayKey: Int) = viewModelScope.launch {
        val albumId = id.value ?: return@launch
        val refs = library.refsInDay(_filter.value.copy(album = albumId, surface = MediaSurface.ALBUM), dayKey)
        val current = _selection.value
        setSelection(if (refs.isNotEmpty() && refs.all { it in current }) current.minus(refs) else current.plusRefs(dayKey, refs))
    }

    fun addAllToBasket() = viewModelScope.launch {
        val r = results.value
        if (r != null) {
            basket.add((r.groups.flatMap { g -> g.hits } + r.others).map { it.item.ref })
        } else {
            basket.add(albums.refs(id.value ?: return@launch, _filter.value))
        }
        usageLog.action("basket_add_all")
    }

    // 끝나면(Done) 화면의 SelectionEffects onDone 이 선택을 푼다.
    fun addSelectionToBasket() = actionsFlow.addToBasket(_selection.value.refs.toList())

    fun shareSelection() = actionsFlow.share(_selection.value.refs.toList())

    /** 내 앨범·장소: 앨범에서 빼기. 자동 분류: 분류에서 빼기. */
    fun removeSelection() = viewModelScope.launch {
        val a = album.value ?: return@launch
        val refs = _selection.value.refs.toList()
        when {
            a.type == AlbumType.CATEGORY && a.category != null -> albums.excludeFromCategory(a.category!!, refs)
            a.storedId() != null -> albums.remove(a.storedId()!!, refs)
            else -> return@launch
        }
        clearSelection()
        usageLog.action("album_remove", refs.size)
        events.send(AlbumEvent.Removed(refs))
    }

    fun undoRemove(refs: List<MediaRef>) = viewModelScope.launch {
        val a = album.value ?: return@launch
        when {
            a.type == AlbumType.CATEGORY && a.category != null -> albums.includeInCategory(a.category!!, refs)
            a.storedId() != null -> albums.add(a.storedId()!!, refs)
        }
        usageLog.action("album_remove_undo", refs.size)
    }

    /** 보호·즐겨찾기·앨범 사진이 섞이면 지우기 전 경고 시트부터. */
    fun trashSelection() = actionsFlow.delete(_selection.value.refs.toList())

    fun unarchiveSelection() = viewModelScope.launch {
        val refs = _selection.value.refs.toList().ifEmpty { return@launch }
        actionsFlow.handleResult(actions.setArchived(refs, false), null) { usageLog.action("unarchive", refs.size) }
    }

    // 앨범 이름은 남기지 않는다(ADR-0012).
    fun rename(name: String) = viewModelScope.launch {
        album.value?.storedId()?.let { albums.rename(it, name); usageLog.action("album_rename") }
    }
    fun setProtected(on: Boolean) = viewModelScope.launch {
        id.value?.let { albums.setProtected(it, on); usageLog.action(if (on) "album_protect_on" else "album_protect_off") }
    }
    fun setArchived(on: Boolean) = viewModelScope.launch {
        id.value?.let { albums.setArchived(it, on); usageLog.action(if (on) "album_archive_on" else "album_archive_off") }
    }
    fun delete(then: () -> Unit) = viewModelScope.launch {
        album.value?.storedId()?.let { albums.delete(it); usageLog.action("album_delete"); then() }
    }
}

/** 앨범 안 기간 칩. 고를 때 지금 시각 기준으로 범위를 푼다. */
enum class AlbumPeriod {
    THIS_MONTH, LAST_MONTH, THIS_YEAR, LAST_YEAR;

    fun range(today: java.time.LocalDate = java.time.LocalDate.now(), zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): app.potoq.core.model.DateRange {
        val (start, end) = when (this) {
            THIS_MONTH -> today.withDayOfMonth(1).let { it to it.plusMonths(1) }
            LAST_MONTH -> today.withDayOfMonth(1).minusMonths(1).let { it to it.plusMonths(1) }
            THIS_YEAR -> today.withDayOfYear(1).let { it to it.plusYears(1) }
            LAST_YEAR -> today.withDayOfYear(1).minusYears(1).let { it to it.plusYears(1) }
        }
        return app.potoq.core.model.DateRange(start.atStartOfDay(zone).toInstant().toEpochMilli(), end.atStartOfDay(zone).toInstant().toEpochMilli())
    }
}

/** 앨범 안 조건 칩을 하나도 고르지 않은 상태(앨범 안 규칙: [MediaSurface.ALBUM]). */
internal val AlbumNoConditions = MediaFilter(MediaSurface.ALBUM)
