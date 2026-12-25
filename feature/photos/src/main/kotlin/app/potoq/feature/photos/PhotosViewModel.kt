package app.potoq.feature.photos

import app.potoq.core.common.diag.UsageLog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import app.potoq.core.domain.AnalysisRepository
import app.potoq.core.domain.CleanupRepository
import app.potoq.core.domain.LibraryRepository
import app.potoq.core.domain.MediaActions
import app.potoq.core.domain.ModelRepository
import app.potoq.core.domain.PermissionState
import app.potoq.core.domain.SettingsRepository
import app.potoq.core.domain.usecase.SelectAllInDayUseCase
import app.potoq.core.model.AccessLevel
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaRef
import app.potoq.core.model.TimelineLayout
import app.potoq.core.model.TimelineRow
import app.potoq.core.ui.selection.SelectionActions
import app.potoq.core.ui.grid.GridStep
import app.potoq.core.ui.grid.MediaSelection
import app.potoq.core.ui.status.StatusBannerKind
import dagger.hilt.android.lifecycle.HiltViewModel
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

@HiltViewModel
class PhotosViewModel @Inject constructor(
    private val library: LibraryRepository,
    private val analysis: AnalysisRepository,
    private val models: ModelRepository,
    private val settings: SettingsRepository,
    private val actions: MediaActions,
    private val permissions: PermissionState,
    private val selectAllInDay: SelectAllInDayUseCase,
    private val cleanup: CleanupRepository,
    /** 선택 동작 공통 흐름(지우기 전 경고·시스템 확인·되돌리기·앨범에). 성공은 Done 하나뿐. */
    val actionsFlow: SelectionActions,
    /** 사용 기록(ADR-0012, 디버그만). SelectionActions 가 남기는 공통 동작은 여기서 다시 남기지 않는다. */
    private val usageLog: UsageLog,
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

    /** 사진 위치 권한. 처음엔 true 로 두어 확인 전 요청하지 않는다. */
    val mediaLocationGranted: StateFlow<Boolean> = permissions.mediaLocationGranted()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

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

    fun setPhotosOnly(value: Boolean) = viewModelScope.launch {
        settings.update { it.copy(photosOnly = value) }
        usageLog.action(if (value) "photos_only_on" else "photos_only_off")
    }

    fun setStep(step: GridStep) = viewModelScope.launch {
        settings.update { it.copy(gridColumns = step.columns.coerceAtMost(6), monthlyGrid = step.monthly) }
        usageLog.action(if (step.monthly) "grid_step_monthly" else "grid_step_${step.columns}")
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
        actionsFlow.attach(viewModelScope)
        usageLog.screen("photos")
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
        usageLog.action(if (added.isEmpty()) "select_day_off" else "select_day", (added.size + removed.size))
    }

    fun selectAll() = viewModelScope.launch {
        val layout = layout.value ?: return@launch
        val f = MediaFilter(photosOnly = photosOnly.value)
        var sel = _selection.value
        layout.days.forEach { day -> sel = sel.plusRefs(day, library.refsInDay(f, day)) }
        _selection.value = sel
        usageLog.action("select_all", sel.refs.size)
    }

    fun dismissBanner(kind: StatusBannerKind) {
        if (kind is StatusBannerKind.JustCompleted) viewModelScope.launch { analysis.acknowledgeCompletion() }
        dismissedBanner.value = kind::class.java
        usageLog.action("banner_dismiss_${kind::class.java.simpleName}")
    }

    fun startDownload(allowMetered: Boolean = true) = viewModelScope.launch {
        // 사진 탭 배너에서 받기 = 처음 받기를 미뤘거나 실패한 뒤 다시 받기.
        usageLog.action(if (allowMetered) "model_download_retry_metered" else "model_download_retry")
        actionsFlow.handleResult(models.start(allowMetered), null)
    }

    fun resumeAnalysis() = viewModelScope.launch { analysis.resume(); usageLog.action("analysis_resume") }
    fun analyzeNow() = viewModelScope.launch { analysis.analyzeAllNow(); usageLog.action("analysis_now") }
    fun refreshPermission() = viewModelScope.launch { permissions.refresh(); library.refresh() }

    // ---- 선택 동작

    private fun selected(): List<MediaRef> = _selection.value.refs.toList()

    // 끝나면(Done) 화면의 SelectionEffects onDone 이 선택을 푼다. 거절·실패면 선택이 그대로 남는다.
    fun addToBasket() = actionsFlow.addToBasket(selected())

    fun share(stripLocation: Boolean? = null) = actionsFlow.share(selected(), stripLocation)

    fun delete() = actionsFlow.delete(selected())

    fun favorite() = actionsFlow.favorite(selected(), true)

    fun archive() = viewModelScope.launch {
        val refs = selected().ifEmpty { return@launch }
        actionsFlow.handleResult(actions.setArchived(refs, true), null) { usageLog.action("archive", refs.size) }
    }

    fun pickAlbum() = actionsFlow.pickAlbum(selected())
}
