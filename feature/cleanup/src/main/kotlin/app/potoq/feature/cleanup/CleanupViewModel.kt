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

    fun setOldCaptureDays(days: Int) = viewModelScope.launch {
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
