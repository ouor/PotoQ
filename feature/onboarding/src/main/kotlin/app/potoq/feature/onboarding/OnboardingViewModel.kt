package app.potoq.feature.onboarding

import app.potoq.core.common.diag.UsageLog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.potoq.core.domain.LibraryRepository
import app.potoq.core.domain.ModelRepository
import app.potoq.core.domain.PermissionState
import app.potoq.core.model.AccessLevel
import app.potoq.core.model.ActionResult
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaSurface
import app.potoq.core.model.ModelRequirements
import app.potoq.core.model.ModelState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class OnboardingStep { ACCESS, PARTIAL, DOWNLOAD }

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val permissions: PermissionState,
    private val models: ModelRepository,
    private val library: LibraryRepository,
    /** 사용 기록(ADR-0012, 디버그만). */
    private val usageLog: UsageLog,
) : ViewModel() {
    val access: StateFlow<AccessLevel?> = permissions.media().stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val modelState: StateFlow<ModelState?> = models.state().stateIn(viewModelScope, SharingStarted.Eagerly, null)
    /** 일부만 허용: 고른 장 수. 앱 안 숨김(보관·분석 제외 폴더)과 상관없이 볼 수 있게 된 사진 전부를 센다. */
    val partialCount: StateFlow<Int> = library.layout(MediaFilter(MediaSurface.LIBRARY)).map { it.mediaCount }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val _requirements = MutableStateFlow<ModelRequirements?>(null)
    val requirements: StateFlow<ModelRequirements?> = _requirements

    private val _step = MutableStateFlow(OnboardingStep.ACCESS)
    val step: StateFlow<OnboardingStep> = _step

    init {
        viewModelScope.launch { _requirements.value = models.requirements() }
        usageLog.screen("onboarding")
    }

    /** 권한 대화상자에서 돌아왔을 때. */
    fun onPermissionResult() = viewModelScope.launch {
        permissions.refresh()
        library.refresh()
    }

    /** 권한 상태가 바뀌면 다음 단계로(모두 허용 → 받기, 일부 → 고른 사진). */
    fun advanceFor(level: AccessLevel) {
        val before = _step.value
        _step.value = when (level) {
            AccessLevel.NONE -> OnboardingStep.ACCESS
            AccessLevel.PARTIAL -> if (_step.value == OnboardingStep.DOWNLOAD) OnboardingStep.DOWNLOAD else OnboardingStep.PARTIAL
            AccessLevel.FULL -> OnboardingStep.DOWNLOAD
        }
        if (_step.value != before) usageLog.action("onboarding_access_${level.name.lowercase()}")
    }

    fun continueFromPartial() {
        usageLog.action("onboarding_partial_continue")
        _step.value = OnboardingStep.DOWNLOAD
    }

    fun back() {
        _step.value = OnboardingStep.ACCESS
    }

    fun startDownload(allowMetered: Boolean) = viewModelScope.launch {
        val retry = modelState.value is ModelState.Failed
        usageLog.action((if (retry) "model_download_retry" else "model_download_start") + if (allowMetered) "_metered" else "")
        val r = models.start(allowMetered)
        if (r is ActionResult.Failed) usageLog.error("model_download", r.reason.name)
    }
}
