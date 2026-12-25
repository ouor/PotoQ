package app.potoq.feature.viewer

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import app.potoq.core.domain.AlbumRepository
import app.potoq.core.domain.AnalysisRepository
import app.potoq.core.domain.BasketRepository
import app.potoq.core.domain.FeatureAvailability
import app.potoq.core.domain.LibraryRepository
import app.potoq.core.domain.MediaActions
import app.potoq.core.domain.ModelRepository
import app.potoq.core.domain.SimilarRepository
import app.potoq.core.domain.ViewerRepository
import app.potoq.core.domain.usecase.ShareUseCase
import app.potoq.core.domain.usecase.TrashChoice
import app.potoq.core.domain.usecase.TrashWithWarningsUseCase
import app.potoq.core.model.ActionResult
import app.potoq.core.model.AlbumId
import app.potoq.core.model.AlbumSummary
import app.potoq.core.model.AnalysisStatus
import app.potoq.core.model.FailReason
import app.potoq.core.model.FeatureState
import app.potoq.core.model.Features
import app.potoq.core.model.MediaDetails
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.model.MotionVideo
import app.potoq.core.model.ModelState
import app.potoq.core.model.OcrBlocks
import app.potoq.core.model.PlatformRequest
import app.potoq.core.model.SentRecord
import app.potoq.core.model.ViewerContext
import app.potoq.core.ui.common.message
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface ViewerEvent {
    data class Trashed(val ref: MediaRef) : ViewerEvent
    data object Restored : ViewerEvent
    data object AddedToBasket : ViewerEvent
    data class Message(val text: String) : ViewerEvent
    data class Launch(val request: PlatformRequest) : ViewerEvent
}

/** 정보 패널에 보일 것 한 묶음. */
data class InfoState(
    val details: MediaDetails? = null,
    val similar: List<MediaItem> = emptyList(),
    val sent: List<SentRecord> = emptyList(),
)

/**
 * SC-02 뷰어. 화면 키의 [ViewerContext] 문자열로 만든다(팩토리 대신 [init]).
 */
@HiltViewModel
class ViewerViewModel @Inject constructor(
    private val viewer: ViewerRepository,
    private val library: LibraryRepository,
    private val actions: MediaActions,
    private val basket: BasketRepository,
    private val albums: AlbumRepository,
    private val similar: SimilarRepository,
    private val share: ShareUseCase,
    private val trashWithWarnings: TrashWithWarningsUseCase,
    features: FeatureAvailability,
    analysis: AnalysisRepository,
    models: ModelRepository,
) : ViewModel() {
    private val context = MutableStateFlow<ViewerContext?>(null)

    val pages: Flow<PagingData<MediaItem>> = context.filterNotNull().flatMapLatest { viewer.pagerSource(it) }.cachedIn(viewModelScope)

    private val _startIndex = MutableStateFlow<Int?>(null)
    val startIndex: StateFlow<Int?> = _startIndex

    private val current = MutableStateFlow<MediaRef?>(null)

    val item: StateFlow<MediaItem?> = current.flatMapLatest { ref -> ref?.let { library.item(it) } ?: flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val memo: StateFlow<String?> = current.flatMapLatest { ref -> ref?.let { viewer.memo(it) } ?: flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val info: StateFlow<InfoState> = current.flatMapLatest { ref ->
        if (ref == null) {
            flowOf(InfoState())
        } else {
            viewer.sentRecords(ref).mapLatest { sent ->
                InfoState(details = library.details(ref), similar = similar.previewRow(ref, 8), sent = sent)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InfoState())

    /** 움직이는 사진이면 그 동영상 구간(가짜 데이터는 늘 null). */
    val motion: StateFlow<MotionVideo?> = current.mapLatest { ref -> ref?.takeIf { it.kind == MediaKind.IMAGE }?.let { viewer.motionVideo(it) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val textBlocks: StateFlow<OcrBlocks?> = current.mapLatest { ref -> ref?.let { viewer.textBlocks(it) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val features: StateFlow<Features?> = features.state().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val analysis: StateFlow<AnalysisStatus?> = analysis.status().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val model: StateFlow<ModelState?> = models.state().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val userAlbums: StateFlow<List<AlbumSummary>> = albums.albums().map { it.userAlbums }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _pending = MutableStateFlow<ActionResult.NeedsUserConfirmation?>(null)
    val pending: StateFlow<ActionResult.NeedsUserConfirmation?> = _pending
    private var pendingEvent: ViewerEvent? = null

    private val events = Channel<ViewerEvent>(Channel.BUFFERED)
    val eventFlow: Flow<ViewerEvent> = events.receiveAsFlow()

    var viewerContext: ViewerContext? = null
        private set

    fun init(encoded: String) {
        if (context.value != null) return
        val ctx = ViewerContext.decode(encoded)
        viewerContext = ctx
        context.value = ctx
        current.value = ctx.start
        viewModelScope.launch { _startIndex.value = viewer.startIndex(ctx) }
    }

    fun onPage(ref: MediaRef?) {
        if (ref != null) current.value = ref
    }

    val similarReady: Boolean get() = features.value?.similar?.let { it != FeatureState.NEEDS_MODEL } ?: false

    fun toggleFavorite() = viewModelScope.launch {
        val it = item.value ?: return@launch
        run(actions.setFavorite(listOf(it.ref), !it.isFavorite), null)
    }

    fun trash(ref: MediaRef) = viewModelScope.launch {
        // 한 장 뷰어 삭제: 경고는 지우기 전 경고 표에 걸릴 때만(즐겨찾기·앨범·보호). 뷰어에서는 바로 휴지통 + 되돌리기.
        run(trashWithWarnings.execute(listOf(ref), TrashChoice.ALL), ViewerEvent.Trashed(ref))
    }

    fun undoTrash(ref: MediaRef) = viewModelScope.launch { run(actions.restore(listOf(ref)), null) }

    fun restore(ref: MediaRef) = viewModelScope.launch { run(actions.restore(listOf(ref)), ViewerEvent.Restored) }

    fun deleteForever(ref: MediaRef) = viewModelScope.launch { run(actions.deleteForever(listOf(ref)), null) }

    fun setArchived(ref: MediaRef, archived: Boolean) = viewModelScope.launch { run(actions.setArchived(listOf(ref), archived), null) }

    fun addToBasket(ref: MediaRef) = viewModelScope.launch {
        basket.add(listOf(ref))
        events.send(ViewerEvent.AddedToBasket)
    }

    fun addToAlbum(ref: MediaRef, album: AlbumSummary) = viewModelScope.launch {
        (album.id as? AlbumId.Stored)?.let { albums.add(it.id, listOf(ref)) }
    }

    fun createAlbum(ref: MediaRef, name: String) = viewModelScope.launch { albums.create(name, listOf(ref)) }

    fun share(ref: MediaRef, stripLocation: Boolean? = null) = viewModelScope.launch {
        events.send(ViewerEvent.Launch(share.invoke(listOf(ref), stripLocation).request))
    }

    fun saveMemo(ref: MediaRef, text: String) = viewModelScope.launch {
        val r = viewer.setMemo(ref, text.ifBlank { null })
        if (r is ActionResult.Failed) events.send(ViewerEvent.Message(r.reason.message()))
    }

    fun deleteSentRecord(id: Long) = viewModelScope.launch { viewer.deleteSentRecord(id) }

    fun onConfirmed(granted: Boolean) = viewModelScope.launch {
        val p = _pending.value ?: return@launch
        _pending.value = null
        run(actions.complete(p.token, granted), pendingEvent)
    }

    private suspend fun run(result: ActionResult, onDone: ViewerEvent?) {
        when (result) {
            ActionResult.Done -> onDone?.let { events.send(it) }
            is ActionResult.NeedsUserConfirmation -> {
                pendingEvent = onDone
                _pending.value = result
            }
            is ActionResult.Failed -> if (result.reason != FailReason.USER_CANCELLED) events.send(ViewerEvent.Message(result.reason.message()))
        }
    }
}
