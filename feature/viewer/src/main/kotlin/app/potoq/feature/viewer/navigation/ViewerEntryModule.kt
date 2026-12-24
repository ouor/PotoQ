package app.potoq.feature.viewer.navigation

import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.ViewerKey
import app.potoq.core.ui.M0Placeholder
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ActivityRetainedComponent
import dagger.multibindings.IntoSet

/** viewer 화면 등록(ADR-0011). M0: 빈 화면. */
@Module
@InstallIn(ActivityRetainedComponent::class)
object ViewerEntryModule {
    @Provides
    @IntoSet
    fun entries(): EntryProviderInstaller = EntryProviderInstaller { _ ->
        entry<ViewerKey> { M0Placeholder("ViewerKey") }
    }
}
