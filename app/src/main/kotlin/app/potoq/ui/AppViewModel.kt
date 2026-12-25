package app.potoq.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.potoq.core.domain.PermissionState
import app.potoq.core.model.AccessLevel
import app.potoq.core.domain.BasketRepository
import app.potoq.core.domain.SettingsRepository
import app.potoq.core.model.MediaItem
import app.potoq.core.model.Settings
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class AppStart { Loading, Onboarding, Main }

/** 앱 골격 상태: 첫 실행 여부, 바구니 막대, 테마 설정. */
@HiltViewModel
class AppViewModel @Inject constructor(
    basketRepository: BasketRepository,
    private val settingsRepository: SettingsRepository,
    permissions: PermissionState,
) : ViewModel() {
    /** 사진 접근: 없으면 바구니 막대를 띄우지 않는다(S2-25). */
    val access: StateFlow<AccessLevel?> = permissions.media()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _start = MutableStateFlow(AppStart.Loading)
    val start: StateFlow<AppStart> = _start

    val basket: StateFlow<List<MediaItem>> = basketRepository.basket()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val settings: StateFlow<Settings> = settingsRepository.settings()
        .stateIn(viewModelScope, SharingStarted.Eagerly, Settings())

    init {
        viewModelScope.launch {
            // 시작할 때 한 번만 정한다(DOMAIN_API 7.6): 첫 실행 마지막 단계를 지났는지로 판단. 권한은 각 탭의 빈 상태가 처리한다.
            _start.value = if (settingsRepository.settings().first().onboardingDone) AppStart.Main else AppStart.Onboarding
        }
    }

    /** "기본 갤러리로 설정" 시트(L-13)는 한 번만. */
    fun markDefaultGalleryPromptShown() {
        viewModelScope.launch { settingsRepository.update { it.copy(defaultGalleryPromptShown = true) } }
    }

    fun finishOnboarding() {
        _start.value = AppStart.Main
        viewModelScope.launch { settingsRepository.update { it.copy(onboardingDone = true) } }
    }
}
