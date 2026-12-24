package app.potoq.feature.onboarding.navigation

import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.OnboardingKey
import app.potoq.core.ui.M0Placeholder
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ActivityRetainedComponent
import dagger.multibindings.IntoSet

/** onboarding 화면 등록(ADR-0011). M0: 빈 화면. */
@Module
@InstallIn(ActivityRetainedComponent::class)
object OnboardingEntryModule {
    @Provides
    @IntoSet
    fun entries(): EntryProviderInstaller = EntryProviderInstaller { _ ->
        entry<OnboardingKey> { M0Placeholder("OnboardingKey") }
    }
}
