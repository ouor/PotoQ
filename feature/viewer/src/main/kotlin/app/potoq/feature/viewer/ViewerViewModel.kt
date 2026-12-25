package app.potoq.feature.viewer

import app.potoq.core.ui.review.ReviewMarksBridge
import java.util.Optional
import app.potoq.core.common.diag.UsageLog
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
import app.potoq.core.ui.selection.SelectionActions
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
import kotlinx.coroutines.flow.combine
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
import app.potoq.core.ui.format.PotoqFormat
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface ViewerEvent {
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
    /** 시스템 확인·휴지통 되돌리기·실패 문구 공통 흐름. 성공은 Done 하나뿐. */
    val actionsFlow: SelectionActions,
    /** 사용 기록(ADR-0012, 디버그만). SelectionActions 가 남기는 공통 동작은 여기서 다시 남기지 않는다. */
    private val usageLog: UsageLog,
    /** 정리 검토 표지(SC-12R): 검토에서 길게 눌러 열었을 때만 쓴다. 없으면(정리 기능이 빠진 조립) 보통 뷰어(ARCHITECTURE r8 3.2-6). */
    reviewMarksOptional: Optional<ReviewMarksBridge>,
) : ViewModel() {
    private val reviewMarks: ReviewMarksBridge? = reviewMarksOptional.orElse(null)
    private val reviewToken = MutableStateFlow<String?>(null)

    /** 검토 묶음의 남길 사진. 검토에서 연 게 아니면 null(보통 동작 막대). */
    val reviewKeep: StateFlow<Set<MediaRef>?> = reviewToken.flatMapLatest { t -> if (t == null || reviewMarks == null) flowOf(null) else reviewMarks.keep(t) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setReviewKeep(ref: MediaRef, keep: Boolean) {
        val t = reviewToken.value ?: return
        val marks = reviewMarks ?: return
        marks.setKeep(t, ref, keep)
        usageLog.action(if (keep) "viewer_review_keep" else "viewer_review_discard")
    }

    init {
        actionsFlow.attach(viewModelScope)
    }

    private val context = MutableStateFlow<ViewerContext?>(null)

    val pages: Flow<PagingData<MediaItem>> = context.filterNotNull().flatMapLatest { viewer.pagerSource(it) }.cachedIn(viewModelScope)

    private val _startIndex = MutableStateFlow<Int?>(null)
    val startIndex: StateFlow<Int?> = _startIndex

    private val current = MutableStateFlow<MediaRef?>(null)

    // 문맥까지 넘긴다: 휴지통 문맥이면 휴지통 사진도 돌려줘서 복구·영구 삭제 막대가 뜬다.
    val item: StateFlow<MediaItem?> = combine(context, current) { c, r -> c to r }
        .flatMapLatest { (c, r) -> if (c != null && r != null) viewer.item(c, r) else flowOf(null) }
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

    /** 지금 사진의 촬영 정보 조각(셔터·조리개·ISO). 고르기·검토 뷰어 머리글(2B-16)에만 쓴다. */
    val shot: StateFlow<List<String>> = combine(reviewToken, current) { t, r -> if (t == null) null else r }
        .mapLatest { ref ->
            ref?.let { runCatching { library.details(it) }.getOrNull() }
                ?.let { PotoqFormat.shot(it.exposureTimeS, it.fNumber, it.iso) }.orEmpty()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 열 수 없는 사진 화면(2B-11)의 파일 이름. 화면에만 쓴다(로그에 남기지 않는다). */
    suspend fun displayName(ref: MediaRef): String? = runCatching { library.details(ref)?.displayName }.getOrNull()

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

    private val events = Channel<ViewerEvent>(Channel.BUFFERED)
    val eventFlow: Flow<ViewerEvent> = events.receiveAsFlow()

    var viewerContext: ViewerContext? = null
        private set

    fun init(encoded: String, review: String? = null) {
        if (context.value != null) return
        reviewToken.value = review
        val ctx = ViewerContext.decode(encoded)
        viewerContext = ctx
        context.value = ctx
        current.value = ctx.start
        usageLog.screen("viewer")
        viewModelScope.launch { _startIndex.value = viewer.startIndex(ctx) }
    }

    fun onPage(ref: MediaRef?) {
        if (ref != null) current.value = ref
    }

    val similarReady: Boolean get() = features.value?.similar?.let { it != FeatureState.NEEDS_MODEL } ?: false

    fun toggleFavorite() = viewModelScope.launch {
        val it = item.value ?: return@launch
        usageLog.action(if (it.isFavorite) "unfavorite" else "favorite")
        actionsFlow.handleResult(actions.setFavorite(listOf(it.ref), !it.isFavorite), null)
    }

    fun trash(ref: MediaRef) = viewModelScope.launch {
        // 한 장 뷰어 삭제: 경고는 지우기 전 경고 표에 걸릴 때만(즐겨찾기·앨범·보호). 뷰어에서는 바로 휴지통 + 되돌리기.
        actionsFlow.handleResult(trashWithWarnings.execute(listOf(ref), TrashChoice.ALL), trashed = listOf(ref))
    }

    fun restore(ref: MediaRef) = viewModelScope.launch {
        actionsFlow.handleResult(actions.restore(listOf(ref)), null) {
            usageLog.action("restore")
            events.send(ViewerEvent.Restored)
        }
    }

    fun deleteForever(ref: MediaRef) = viewModelScope.launch {
        actionsFlow.handleResult(actions.deleteForever(listOf(ref)), null) { usageLog.action("delete_forever") }
    }

    fun setArchived(ref: MediaRef, archived: Boolean) = viewModelScope.launch {
        actionsFlow.handleResult(actions.setArchived(listOf(ref), archived), null) { usageLog.action(if (archived) "archive" else "unarchive") }
    }

    fun addToBasket(ref: MediaRef) = viewModelScope.launch {
        basket.add(listOf(ref))
        usageLog.action("basket_add")
        events.send(ViewerEvent.AddedToBasket)
    }

    fun addToAlbum(ref: MediaRef, album: AlbumSummary) = viewModelScope.launch {
        (album.id as? AlbumId.Stored)?.let { albums.add(it.id, listOf(ref)); usageLog.action("album_add") }
    }

    fun createAlbum(ref: MediaRef, name: String) = viewModelScope.launch {
        albums.create(name, listOf(ref))
        usageLog.action("album_create")
    }

    fun share(ref: MediaRef, stripLocation: Boolean? = null) = viewModelScope.launch {
        usageLog.action(if (stripLocation == true) "share_strip_location" else "share")
        events.send(ViewerEvent.Launch(share.invoke(listOf(ref), stripLocation).request))
    }

    fun saveMemo(ref: MediaRef, text: String) = viewModelScope.launch {
        val r = viewer.setMemo(ref, text.ifBlank { null })
        if (r is ActionResult.Failed) {
            usageLog.error("viewer", "memo_${r.reason.name}")
            events.send(ViewerEvent.Message(r.reason.message()))
        } else {
            usageLog.action(if (text.isBlank()) "memo_clear" else "memo_save") // 메모 글자는 남기지 않는다
        }
    }

    fun deleteSentRecord(id: Long) = viewModelScope.launch {
        viewer.deleteSentRecord(id)
        usageLog.action("sent_record_delete")
    }
}
