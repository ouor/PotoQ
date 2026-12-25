package app.potoq.feature.photos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import app.potoq.core.domain.AlbumRepository
import app.potoq.core.domain.AnalysisRepository
import app.potoq.core.domain.BasketRepository
import app.potoq.core.domain.CleanupRepository
import app.potoq.core.domain.LibraryRepository
import app.potoq.core.domain.MediaActions
import app.potoq.core.domain.ModelRepository
import app.potoq.core.domain.PermissionState
import app.potoq.core.domain.SettingsRepository
import app.potoq.core.domain.usecase.SelectAllInDayUseCase
import app.potoq.core.domain.usecase.ShareUseCase
import app.potoq.core.domain.usecase.TrashChoice
import app.potoq.core.domain.usecase.TrashPlan
import app.potoq.core.domain.usecase.TrashWithWarningsUseCase
import app.potoq.core.model.AccessLevel
import app.potoq.core.model.ActionResult
import app.potoq.core.model.AlbumId
import app.potoq.core.model.AlbumSummary
import app.potoq.core.model.FailReason
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaRef
import app.potoq.core.model.PlatformRequest
import app.potoq.core.model.TimelineLayout
import app.potoq.core.model.TimelineRow
import app.potoq.core.ui.common.message
import app.potoq.core.ui.grid.GridStep
import app.potoq.core.ui.grid.MediaSelection
import app.potoq.core.ui.status.StatusBannerKind
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/** 사진 탭에서 한 번만 보여줄 것(스낵바, 시스템 요청). */
sealed interface PhotosEvent {
    data class Trashed(val refs: List<MediaRef>) : PhotosEvent
    data class Message(val text: String) : PhotosEvent
    data class Launch(val request: PlatformRequest) : PhotosEvent
}

@HiltViewModel
class PhotosViewModel @Inject constructor(
    private val library: LibraryRepository,
    private val analysis: AnalysisRepository,
    private val models: ModelRepository,
    private val settings: SettingsRepository,
    private val basket: BasketRepository,
    private val actions: MediaActions,
    private val albums: AlbumRepository,
    private val permissions: PermissionState,
    private val trashWithWarnings: TrashWithWarningsUseCase,
    private val selectAllInDay: SelectAllInDayUseCase,
    private val share: ShareUseCase,
    private val cleanup: CleanupRepository,
) : ViewModel() {

    val photosOnly: StateFlow<Boolean> = settings.settings().map { it.photosOnly }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val step: StateFlow<GridStep> = settings.settings().map { GridStep.from(it.gridColumns, it.monthlyGrid) }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, GridStep.DEFAULT)

    private val filter: Flow<MediaFilter> = photosOnly.map { MediaFilter(photosOnly = it) }

    val layout: StateFlow<TimelineLayout?> = filter.flatMapLatest { library.layout(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val timeline: Flow<PagingData<TimelineRow>> = filter.flatMapLatest { library.timeline(it) }.cachedIn(viewModelScope)

    val access: StateFlow<AccessLevel?> = library.accessLevel()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val dismissedBanner = MutableStateFlow<Class<*>?>(null)
    private val downloadBytes = MutableStateFlow<Long?>(null)

    val banner: StateFlow<StatusBannerKind?> = combine(models.state(), analysis.status(), dismissedBanner, downloadBytes) { m, a, dismissed, bytes ->
        StatusBannerKind.from(m, a, bytes)?.takeUnless { it::class.java == dismissed }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _selection = MutableStateFlow(MediaSelection.EMPTY)
    val selection: StateFlow<MediaSelection> = _selection
    /** 선택 막대 부제목 용량(DOMAIN_API 7.7). 그날 전체 선택분도 정확히. */
    val selectionBytes: StateFlow<Long> = _selection.mapLatest { if (it.isEmpty) 0L else library.totalBytes(it.refs) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)
    private val _selectionMode = MutableStateFlow(false)
    val selectionMode: StateFlow<Boolean> = _selectionMode

    /** 지우기 전 경고 시트(즐겨찾기·앨범·보호 사진이 섞였을 때). */
    private val _warning = MutableStateFlow<TrashPlan.NeedsChoice?>(null)
    val warning: StateFlow<TrashPlan.NeedsChoice?> = _warning

    private val _pending = MutableStateFlow<ActionResult.NeedsUserConfirmation?>(null)
    val pending: StateFlow<ActionResult.NeedsUserConfirmation?> = _pending
    private var pendingTrash: List<MediaRef>? = null

    val userAlbums: StateFlow<List<AlbumSummary>> = albums.albums().map { it.userAlbums }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val events = Channel<PhotosEvent>(Channel.BUFFERED)
    val eventFlow: Flow<PhotosEvent> = events.receiveAsFlow()

    fun setPhotosOnly(value: Boolean) = viewModelScope.launch { settings.update { it.copy(photosOnly = value) } }

    fun setStep(step: GridStep) = viewModelScope.launch {
        settings.update { it.copy(gridColumns = step.columns.coerceAtMost(6), monthlyGrid = step.monthly) }
    }

    /** "오늘 찍은 사진 고르기": 오늘 사진이 2장 이상일 때만 (묶음 id, 장수). 없으면 null → 칩을 그리지 않는다. */
    private val today = MutableStateFlow(LocalDate.now())

    /** 화면이 자정·시간 변경을 알려 준다(`rememberToday`). */
    fun setToday(date: LocalDate) {
        today.value = date
    }

    val todayPick: StateFlow<Pair<Long, Int>?> = combine(layout, today) { l, d -> l to d }.mapLatest { (l, d) ->
        val today = d.year * 10000 + d.monthValue * 100 + d.dayOfMonth
        val count = if (l != null && l.days.isNotEmpty() && l.days[0] == today) l.counts[0] else 0
        // 칩 숫자 = 열었을 때 보게 될 고르기 묶음 장수(보호·즐겨찾기 사진은 빠진다).
        if (count < 2) null else cleanup.dayPickGroup(today)?.let { id -> cleanup.group(id).first()?.members?.size?.takeIf { it >= 2 }?.let { id to it } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch { downloadBytes.value = models.requirements().downloadBytes }
    }

    /** 그리드가 바꾼 선택. 마지막 한 장을 풀면 선택 모드도 끝난다. */
    fun setSelection(selection: MediaSelection) {
        _selection.value = selection
        _selectionMode.value = !selection.isEmpty
    }

    fun startSelection() {
        _selectionMode.value = true
    }

    fun clearSelection() {
        _selection.value = MediaSelection.EMPTY
        _selectionMode.value = false
    }

    fun toggleDay(dayKey: Int) = viewModelScope.launch {
        val f = MediaFilter(photosOnly = photosOnly.value)
        val current = _selection.value
        val next = selectAllInDay(f, dayKey, current.refs)
        val removed = current.refs - next
        val added = next - current.refs
        _selection.value = current.minus(removed).plusRefs(dayKey, added)
    }

    fun selectAll() = viewModelScope.launch {
        val layout = layout.value ?: return@launch
        val f = MediaFilter(photosOnly = photosOnly.value)
        var sel = _selection.value
        layout.days.forEach { day -> sel = sel.plusRefs(day, library.refsInDay(f, day)) }
        _selection.value = sel
    }

    fun dismissBanner(kind: StatusBannerKind) {
        if (kind is StatusBannerKind.JustCompleted) viewModelScope.launch { analysis.acknowledgeCompletion() }
        dismissedBanner.value = kind::class.java
    }

    fun startDownload(allowMetered: Boolean = true) = viewModelScope.launch {
        handle(models.start(allowMetered))
    }

    fun resumeAnalysis() = viewModelScope.launch { analysis.resume() }
    fun analyzeNow() = viewModelScope.launch { analysis.analyzeAllNow() }
    fun refreshPermission() = viewModelScope.launch { permissions.refresh(); library.refresh() }

    // ---- 선택 동작

    private fun selected(): List<MediaRef> = _selection.value.refs.toList()

    fun addToBasket() = viewModelScope.launch {
        basket.add(selected())
        clearSelection()
    }

    fun share(stripLocation: Boolean? = null) = viewModelScope.launch {
        val refs = selected().ifEmpty { return@launch }
        val session = share.invoke(refs, stripLocation)
        events.send(PhotosEvent.Launch(session.request))
    }

    fun delete() = viewModelScope.launch {
        when (val plan = trashWithWarnings.check(selected())) {
            is TrashPlan.Ready -> trash(plan.refs, TrashChoice.ALL, null)
            is TrashPlan.NeedsChoice -> _warning.value = plan
        }
    }

    fun resolveWarning(choice: TrashChoice?) = viewModelScope.launch {
        val plan = _warning.value ?: return@launch
        _warning.value = null
        if (choice != null) trash(plan.refs, choice, plan)
    }

    private suspend fun trash(refs: List<MediaRef>, choice: TrashChoice, plan: TrashPlan.NeedsChoice?) {
        val target = if (choice == TrashChoice.SKIP_FLAGGED && plan != null) refs.filterNot { it in plan.warnings.flagged } else refs
        pendingTrash = target
        val result = trashWithWarnings.execute(refs, choice, plan?.warnings)
        handle(result)
    }

    fun favorite() = viewModelScope.launch {
        val refs = selected()
        pendingTrash = null
        handle(actions.setFavorite(refs, true))
        clearSelection()
    }

    fun archive() = viewModelScope.launch {
        val refs = selected()
        pendingTrash = null
        handle(actions.setArchived(refs, true))
        clearSelection()
    }

    fun addToAlbum(album: AlbumSummary) = viewModelScope.launch {
        val id = (album.id as? AlbumId.Stored)?.id ?: return@launch
        albums.add(id, selected())
        clearSelection()
    }

    fun createAlbum(name: String) = viewModelScope.launch {
        albums.create(name, selected())
        clearSelection()
    }

    fun undoTrash(refs: List<MediaRef>) = viewModelScope.launch {
        pendingTrash = null
        handle(actions.restore(refs))
    }

    fun onConfirmed(granted: Boolean) = viewModelScope.launch {
        val p = _pending.value ?: return@launch
        _pending.value = null
        handle(actions.complete(p.token, granted))
    }

    private suspend fun handle(result: ActionResult) {
        when (result) {
            ActionResult.Done -> {
                pendingTrash?.let {
                    events.send(PhotosEvent.Trashed(it))
                    clearSelection()
                }
                pendingTrash = null
            }
            is ActionResult.NeedsUserConfirmation -> _pending.value = result
            is ActionResult.Failed -> {
                pendingTrash = null
                if (result.reason != FailReason.USER_CANCELLED) events.send(PhotosEvent.Message(failText(result.reason)))
            }
        }
    }

    private fun failText(reason: FailReason) = reason.message()
}
