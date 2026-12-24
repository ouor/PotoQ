package app.potoq.feature.cleanup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.potoq.core.domain.AnalysisRepository
import app.potoq.core.domain.CleanupRepository
import app.potoq.core.domain.ModelRepository
import app.potoq.core.domain.SettingsRepository
import app.potoq.core.domain.TrashRepository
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
    settings: SettingsRepository,
) : ViewModel() {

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
}
