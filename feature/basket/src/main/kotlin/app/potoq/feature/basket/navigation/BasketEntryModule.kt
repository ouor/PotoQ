package app.potoq.feature.basket.navigation

import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.BasketKey
import app.potoq.core.ui.M0Placeholder
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ActivityRetainedComponent
import dagger.multibindings.IntoSet

/** basket 화면 등록(ADR-0011). M0: 빈 화면. */
@Module
@InstallIn(ActivityRetainedComponent::class)
object BasketEntryModule {
    @Provides
    @IntoSet
    fun entries(): EntryProviderInstaller = EntryProviderInstaller { _ ->
        entry<BasketKey> { M0Placeholder("BasketKey") }
    }
}
