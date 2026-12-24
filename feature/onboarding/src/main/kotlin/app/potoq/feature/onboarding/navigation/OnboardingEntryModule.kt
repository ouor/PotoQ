package app.potoq.feature.onboarding.navigation

import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.OnboardingKey
import app.potoq.core.navigation.PhotosKey
import app.potoq.feature.onboarding.OnboardingScreen
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ActivityRetainedComponent
import dagger.multibindings.IntoSet

/** SC-00 첫 실행. 끝나면 사진 탭으로(앱 골격이 탭 화면으로 바꾼다). */
@Module
@InstallIn(ActivityRetainedComponent::class)
object OnboardingEntryModule {
    @Provides
    @IntoSet
    fun entries(): EntryProviderInstaller = EntryProviderInstaller { navigator ->
        entry<OnboardingKey> { OnboardingScreen(onDone = { navigator.navigate(PhotosKey) }) }
    }
}
