package app.potoq.feature.cleanup.navigation

import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.CleanupKey
import app.potoq.core.navigation.CleanupListKey
import app.potoq.core.navigation.PickKey
import app.potoq.core.ui.M0Placeholder
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ActivityRetainedComponent
import dagger.multibindings.IntoSet

/** cleanup 화면 등록(ADR-0011). M0: 빈 화면. */
@Module
@InstallIn(ActivityRetainedComponent::class)
object CleanupEntryModule {
    @Provides
    @IntoSet
    fun entries(): EntryProviderInstaller = EntryProviderInstaller { _ ->
        entry<CleanupKey> { M0Placeholder("CleanupKey") }
        entry<CleanupListKey> { M0Placeholder("CleanupListKey") }
        entry<PickKey> { M0Placeholder("PickKey") }
    }
}
