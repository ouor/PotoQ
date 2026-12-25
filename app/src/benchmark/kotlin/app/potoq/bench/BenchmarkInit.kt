package app.potoq.bench

import app.potoq.core.common.init.AppInitializer
import app.potoq.core.domain.SettingsRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.coroutines.runBlocking

/**
 * benchmark 변형 전용: 첫 실행 안내를 건너뛴 상태로 시작한다(측정이 사진 화면에서 시작하도록).
 * 앱 데이터는 benchmark 패키지(`com.ouor.potoq.bench`) 안에만 있고 출시 빌드에는 이 코드가 없다.
 */
@Module
@InstallIn(SingletonComponent::class)
internal object BenchmarkInit {
    @Provides
    @IntoSet
    fun skipOnboarding(settings: SettingsRepository): AppInitializer = AppInitializer {
        // 화면이 설정을 처음 읽기 전에 끝나야 한다. 작은 DataStore 쓰기 하나라 시작 측정에 주는 영향은 작다.
        runBlocking { settings.update { if (it.onboardingDone) it else it.copy(onboardingDone = true) } }
    }
}
