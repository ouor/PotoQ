package app.potoq.feature.cleanup

import app.potoq.core.ui.selection.SelectionActions
import app.potoq.core.common.diag.UsageLog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.potoq.core.domain.AnalysisRepository
import app.potoq.core.domain.CleanupRepository
import app.potoq.core.domain.LibraryRepository
import app.potoq.core.domain.PermissionState
import app.potoq.core.domain.ModelRepository
import app.potoq.core.domain.SettingsRepository
import app.potoq.core.domain.TrashRepository
import app.potoq.core.model.AccessLevel
import app.potoq.core.model.AnalysisStatus
import app.potoq.core.model.CandidateParams
import app.potoq.core.model.CleanupKind
import app.potoq.core.model.CleanupSummary
import app.potoq.core.model.TrashSummary
import app.potoq.core.ui.status.StatusBannerKind
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import app.potoq.core.model.MediaRef
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CleanupViewModel @Inject constructor(
    private val cleanup: CleanupRepository,
    trash: TrashRepository,
    private val analysis: AnalysisRepository,
    models: ModelRepository,
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val permissions: PermissionState,
    private val usage: UsageLog,
    /** 검토 화면에서 지운 뒤 이 탭에서 띄우는 되돌리기(복원도 시스템 확인이 필요할 수 있다). */
    val selectionActions: SelectionActions,
    private val reviewMarks: ReviewMarks,
    private val saved: androidx.lifecycle.SavedStateHandle,
) : ViewModel() {

    init {
        usage.screen("Cleanup")
        selectionActions.attach(viewModelScope)
    }

    /** 사진 접근(SCREENS 2.2): 거부면 EmptyState, 일부만이면 상단 카드. */
    val access: StateFlow<AccessLevel?> = library.accessLevel()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun refreshPermission() = viewModelScope.launch {
        permissions.refresh()
        library.refresh()
    }

    val params: StateFlow<CandidateParams> = settings.settings().map { CandidateParams(it.oldCaptureDays) }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, CandidateParams())

    val summary: StateFlow<CleanupSummary?> = params.flatMapLatest { cleanup.summaryWith(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** "41묶음" — 비슷한 컷 묶음 카드. */
    val burstGroups: StateFlow<List<Long>> = cleanup.groupIds(CleanupKind.SIMILAR_BURST)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val duplicateGroups: StateFlow<List<Long>> = cleanup.groupIds(CleanupKind.DUPLICATE)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val trash: StateFlow<TrashSummary> = trash.summary()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrashSummary.EMPTY)

    val status: StateFlow<AnalysisStatus?> = analysis.status()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val banner: StateFlow<StatusBannerKind?> = models.state().map { StatusBannerKind.from(it, null, null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun analyzeNow() = viewModelScope.launch { analysis.analyzeAllNow() }

    /**
     * 검토에서 지운 뒤의 되돌리기(10초). 화면이 아니라 여기(SavedStateHandle)에 끝 시각과 함께 두어,
     * 회전·탭 이동으로 화면이 다시 붙으면 남은 시간만큼 다시 띄운다(리뷰 Minor 7).
     */
    private val _undo = MutableStateFlow(
        saved.get<String>(SAVED_UNDO_REFS)?.let { refs ->
            PendingUndo(app.potoq.core.model.MediaRefs.decode(refs), saved.get<Long>(SAVED_UNDO_UNTIL) ?: 0L)
        }?.takeIf { it.until > System.currentTimeMillis() },
    )
    val pendingUndo: StateFlow<PendingUndo?> = _undo

    fun offerUndo(refs: List<MediaRef>) {
        if (refs.isEmpty()) return
        val p = PendingUndo(refs, System.currentTimeMillis() + UNDO_MS)
        _undo.value = p
        saved[SAVED_UNDO_REFS] = app.potoq.core.model.MediaRefs.encode(refs)
        saved[SAVED_UNDO_UNTIL] = p.until
    }

    fun undoFinished() {
        _undo.value = null
        saved.remove<String>(SAVED_UNDO_REFS)
        saved.remove<Long>(SAVED_UNDO_UNTIL)
    }

    fun setOldCaptureDays(days: Int) = viewModelScope.launch {
        // 기간이 바뀌면 오래된 캡처 검토의 표지는 다른 후보에 대한 것이다: 처음으로(리뷰 Major 4).
        if (days != params.value.olderThanDays) reviewMarks.clear(CleanupKind.OLD_CAPTURE)
        settings.update { it.copy(oldCaptureDays = days) }
        usage.action("old_capture_days", days)
    }

    /** 오늘 찍은 사진 고르기 묶음(오늘 2장 이상일 때만). */
    suspend fun todayGroup(): Long? {
        val d = java.time.LocalDate.now()
        val id = cleanup.dayPickGroup(d.year * 10000 + d.monthValue * 100 + d.dayOfMonth) ?: return null
        return id.takeIf { (cleanup.group(it).first()?.members?.size ?: 0) >= 2 }
    }
}

/** 검토 뒤 되돌리기 대기(끝 시각 [until], epoch ms). */
data class PendingUndo(val refs: List<MediaRef>, val until: Long)

private const val UNDO_MS = 10_000L
private const val SAVED_UNDO_REFS = "cleanup.undo.refs"
private const val SAVED_UNDO_UNTIL = "cleanup.undo.until"
