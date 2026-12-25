package app.potoq.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.potoq.core.domain.AnalysisRepository
import app.potoq.core.domain.ModelRepository
import app.potoq.core.domain.NetworkLogRepository
import app.potoq.core.domain.PermissionState
import app.potoq.core.domain.SettingsRepository
import app.potoq.core.domain.StorageRepository
import app.potoq.core.model.AccessLevel
import app.potoq.core.model.AnalysisPolicy
import app.potoq.core.model.AnalysisStatus
import app.potoq.core.model.ModelState
import app.potoq.core.model.NetworkLogEntry
import app.potoq.core.model.Settings
import app.potoq.core.model.StorageUsage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** SC-14 설정 홈·개인정보·네트워크 기록·저장 공간이 함께 쓰는 상태. */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepo: SettingsRepository,
    private val analysis: AnalysisRepository,
    private val models: ModelRepository,
    networkLog: NetworkLogRepository,
    private val storage: StorageRepository,
    permissions: PermissionState,
) : ViewModel() {
    val settings: StateFlow<Settings> = settingsRepo.settings().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Settings())
    val status: StateFlow<AnalysisStatus?> = analysis.status().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val model: StateFlow<ModelState?> = models.state().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val log: StateFlow<List<NetworkLogEntry>> = networkLog.entries().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val sentBytes: StateFlow<Long> = networkLog.totalBytesSent().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)
    val usage: StateFlow<StorageUsage?> = storage.usage().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val access: StateFlow<AccessLevel?> = permissions.media().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun update(transform: (Settings) -> Settings) = viewModelScope.launch { settingsRepo.update(transform) }
    fun setPolicy(policy: AnalysisPolicy) = viewModelScope.launch { analysis.setPolicy(policy) }
    fun analyzeNow() = viewModelScope.launch { analysis.analyzeAllNow() }
    fun setPaused(paused: Boolean) = viewModelScope.launch { if (paused) analysis.pause() else analysis.resume() }
    fun clearAnalysis() = viewModelScope.launch { analysis.clearAll() }
    fun downloadModel() = viewModelScope.launch { models.start(allowMetered = false) }
    fun redownloadModel() = viewModelScope.launch { models.redownload(allowMetered = false) }
    fun clearPreviews() = viewModelScope.launch { storage.clearThumbnailCache() }
}
