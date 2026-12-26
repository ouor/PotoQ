package app.potoq.feature.settings

import app.potoq.core.common.diag.UsageLog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.potoq.core.domain.AnalysisRepository
import app.potoq.core.domain.LibraryRepository
import app.potoq.core.domain.ModelRepository
import app.potoq.core.domain.NetworkLogRepository
import app.potoq.core.domain.PermissionState
import app.potoq.core.domain.SettingsRepository
import app.potoq.core.domain.StorageRepository
import app.potoq.core.model.AccessLevel
import app.potoq.core.model.ActionResult
import app.potoq.core.model.AnalysisPolicy
import app.potoq.core.model.AnalysisStatus
import app.potoq.core.model.ModelState
import app.potoq.core.model.NetworkLogEntry
import app.potoq.core.model.Settings
import app.potoq.core.model.StorageUsage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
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
    library: LibraryRepository,
    /** 사용 기록(ADR-0012, 디버그만). [usage] 는 저장 공간 사용량이라 이름을 달리 한다. */
    private val usageLog: UsageLog,
) : ViewModel() {
    val settings: StateFlow<Settings> = settingsRepo.settings().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Settings())
    val status: StateFlow<AnalysisStatus?> = analysis.status().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val model: StateFlow<ModelState?> = models.state().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val log: StateFlow<List<NetworkLogEntry>> = networkLog.entries().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val sentBytes: StateFlow<Long> = networkLog.totalBytesSent().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)
    val usage: StateFlow<StorageUsage?> = storage.usage().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val access: StateFlow<AccessLevel?> = permissions.media().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 분석할 폴더에서 뺀 폴더 수(설정 › 사진 분석 › 분석할 폴더 값). */
    val excludedFolders: StateFlow<Int> = library.folders().map { list -> list.count { it.isAnalysisExcluded } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** 분석 파일 크기: 첫 실행 화면과 같은 출처(받는 양, [ModelRepository.requirements]). 저장 공간 화면은 실제 차지 공간. */
    val modelSize: StateFlow<Long?> = kotlinx.coroutines.flow.flow { emit(models.requirements().downloadBytes) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 분석 파일 출처(2B-17): 버전(릴리스 태그)과 받은 파일들의 SHA-256(`sha256sum` 결과의 해시). */
    val modelSource: StateFlow<app.potoq.core.model.ModelSource?> = kotlinx.coroutines.flow.flow { emit(models.requirements().source) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        usageLog.screen("settings")
    }

    /** 바뀐 설정 항목 이름만 남긴다(값은 남기지 않는다). */
    /** 최근 검색 저장(2B-14): 찾기 홈 메뉴와 같은 길. 끄면 기록을 바로 지우고 지운 개수를 [onWiped] 로. */
    fun setSaveSearchHistory(on: Boolean, onWiped: (Int) -> Unit = {}) = viewModelScope.launch {
        val wiped = settingsRepo.setSaveSearchHistory(on)
        usageLog.action(if (on) "search_history_on" else "search_history_off", wiped)
        if (wiped > 0) onWiped(wiped)
    }

    fun update(transform: (Settings) -> Settings) = viewModelScope.launch {
        var changed = emptyList<String>()
        settingsRepo.update { old -> transform(old).also { changed = changedFields(old, it) } }
        changed.forEach { usageLog.action("setting_$it") }
    }
    fun setPolicy(policy: AnalysisPolicy) = viewModelScope.launch { analysis.setPolicy(policy); usageLog.action("analysis_policy") }
    fun analyzeNow() = viewModelScope.launch { analysis.analyzeAllNow(); usageLog.action("analysis_now") }
    fun setPaused(paused: Boolean) = viewModelScope.launch {
        if (paused) analysis.pause() else analysis.resume()
        usageLog.action(if (paused) "analysis_pause" else "analysis_resume")
    }
    fun clearAnalysis() = viewModelScope.launch { analysis.clearAll(); usageLog.action("analysis_clear") }
    fun downloadModel() = viewModelScope.launch {
        usageLog.action(if (model.value is ModelState.Failed) "model_download_retry" else "model_download_start")
        logFailure(models.start(allowMetered = false))
    }
    fun redownloadModel() = viewModelScope.launch {
        usageLog.action("model_redownload")
        logFailure(models.redownload(allowMetered = false))
    }
    fun clearPreviews() = viewModelScope.launch { storage.clearThumbnailCache(); usageLog.action("thumbnail_cache_clear") }

    private fun logFailure(r: ActionResult) {
        if (r is ActionResult.Failed) usageLog.error("model_download", r.reason.name)
    }

    /** 디버그 기록용: 값이 바뀐 필드 이름. 설정 화면에서 드물게 불리므로 리플렉션 비용은 무시할 만하다. */
    private fun changedFields(old: Settings, new: Settings): List<String> =
        if (old == new) {
            emptyList()
        } else {
            Settings::class.java.declaredFields
                .filter { !java.lang.reflect.Modifier.isStatic(it.modifiers) }
                .filter { f -> f.isAccessible = true; f.get(old) != f.get(new) }
                .map { it.name }
        }
}
