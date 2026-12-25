package app.potoq.feature.albums

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.FlowPreview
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
import app.potoq.core.domain.usecase.ShareUseCase
import app.potoq.core.domain.usecase.TrashChoice
import app.potoq.core.domain.usecase.TrashWithWarningsUseCase
import app.potoq.core.model.ActionResult
import app.potoq.core.model.AlbumId
import app.potoq.core.model.AlbumSummary
import app.potoq.core.model.AlbumType
import app.potoq.core.model.FailReason
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaRef
import app.potoq.core.model.PlatformRequest
import app.potoq.core.model.TimelineLayout
import app.potoq.core.model.TimelineRow
import app.potoq.core.ui.common.message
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
    data class Trashed(val refs: List<MediaRef>) : AlbumEvent
    data class Message(val text: String) : AlbumEvent
    data class Launch(val request: PlatformRequest) : AlbumEvent
}

/** SC-08 앨범 상세. 화면 키의 [AlbumId] 문자열로 [init]. */
@HiltViewModel
class AlbumDetailViewModel @Inject constructor(
    private val albums: AlbumRepository,
    private val basket: BasketRepository,
    private val actions: MediaActions,
    private val share: ShareUseCase,
    private val trashUseCase: TrashWithWarningsUseCase,
    private val library: LibraryRepository,
    private val search: SearchRepository,
) : ViewModel() {
    private val id = MutableStateFlow<AlbumId?>(null)

    /** 조건 칩(기간·보냄·출처). 앨범 자체는 [id] 로 따로 준다. */
    private val _filter = MutableStateFlow(MediaFilter())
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
            if (q.isEmpty()) flowOf(null) else search.search(SearchQuery(text = q, filter = f.copy(album = a, includeArchived = true)))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setQuery(text: String) { _query.value = text }

    fun setPeriod(p: AlbumPeriod?) {
        _period.value = p
        _filter.value = _filter.value.copy(period = p?.range())
    }

    fun setSent(sent: SentFilter) { _filter.value = _filter.value.copy(sent = sent) }

    fun setSource(source: MediaSource?) { _filter.value = _filter.value.copy(sources = setOfNotNull(source)) }

    private val _selection = MutableStateFlow(MediaSelection.EMPTY)
    val selection: StateFlow<MediaSelection> = _selection
    val selectionBytes: StateFlow<Long> = _selection.mapLatest { if (it.isEmpty) 0L else library.totalBytes(it.refs) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)
    private val _selectionMode = MutableStateFlow(false)
    val selectionMode: StateFlow<Boolean> = _selectionMode

    private val _pending = MutableStateFlow<ActionResult.NeedsUserConfirmation?>(null)
    val pending: StateFlow<ActionResult.NeedsUserConfirmation?> = _pending
    private var pendingTrash: List<MediaRef>? = null

    private val events = Channel<AlbumEvent>(Channel.BUFFERED)
    val eventFlow: Flow<AlbumEvent> = events.receiveAsFlow()

    fun init(encoded: String) {
        if (id.value == null) id.value = AlbumId.decode(encoded)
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
        val refs = library.refsInDay(_filter.value.copy(album = albumId, includeArchived = true), dayKey)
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
    }

    fun addSelectionToBasket() = viewModelScope.launch {
        basket.add(_selection.value.refs.toList())
        clearSelection()
    }

    fun shareSelection() = viewModelScope.launch {
        val refs = _selection.value.refs.toList().ifEmpty { return@launch }
        events.send(AlbumEvent.Launch(share.invoke(refs).request))
    }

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
        events.send(AlbumEvent.Removed(refs))
    }

    fun undoRemove(refs: List<MediaRef>) = viewModelScope.launch {
        val a = album.value ?: return@launch
        when {
            a.type == AlbumType.CATEGORY && a.category != null -> albums.includeInCategory(a.category!!, refs)
            a.storedId() != null -> albums.add(a.storedId()!!, refs)
        }
    }

    fun trashSelection() = viewModelScope.launch {
        val refs = _selection.value.refs.toList()
        pendingTrash = refs
        handle(trashUseCase.execute(refs, TrashChoice.ALL))
    }

    fun undoTrash(refs: List<MediaRef>) = viewModelScope.launch { pendingTrash = null; handle(actions.restore(refs)) }

    fun unarchiveSelection() = viewModelScope.launch {
        pendingTrash = null
        handle(actions.setArchived(_selection.value.refs.toList(), false))
        clearSelection()
    }

    fun rename(name: String) = viewModelScope.launch { album.value?.storedId()?.let { albums.rename(it, name) } }
    fun setProtected(on: Boolean) = viewModelScope.launch { id.value?.let { albums.setProtected(it, on) } }
    fun setArchived(on: Boolean) = viewModelScope.launch { id.value?.let { albums.setArchived(it, on) } }
    fun delete(then: () -> Unit) = viewModelScope.launch { album.value?.storedId()?.let { albums.delete(it); then() } }

    fun onConfirmed(granted: Boolean) = viewModelScope.launch {
        val p = _pending.value ?: return@launch
        _pending.value = null
        handle(actions.complete(p.token, granted))
    }

    private suspend fun handle(result: ActionResult) {
        when (result) {
            ActionResult.Done -> {
                pendingTrash?.let { events.send(AlbumEvent.Trashed(it)); clearSelection() }
                pendingTrash = null
            }
            is ActionResult.NeedsUserConfirmation -> _pending.value = result
            is ActionResult.Failed -> {
                pendingTrash = null
                if (result.reason != FailReason.USER_CANCELLED) events.send(AlbumEvent.Message(result.reason.message()))
            }
        }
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
