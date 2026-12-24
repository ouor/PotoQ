package app.potoq.feature.settings.navigation

import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.SettingsKey
import app.potoq.core.navigation.PrivacyKey
import app.potoq.core.navigation.NetworkLogKey
import app.potoq.core.navigation.StorageKey
import app.potoq.core.ui.M0Placeholder
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ActivityRetainedComponent
import dagger.multibindings.IntoSet

/** settings 화면 등록(ADR-0011). M0: 빈 화면. */
@Module
@InstallIn(ActivityRetainedComponent::class)
object SettingsEntryModule {
    @Provides
    @IntoSet
    fun entries(): EntryProviderInstaller = EntryProviderInstaller { _ ->
        entry<SettingsKey> { M0Placeholder("SettingsKey") }
        entry<PrivacyKey> { M0Placeholder("PrivacyKey") }
        entry<NetworkLogKey> { M0Placeholder("NetworkLogKey") }
        entry<StorageKey> { M0Placeholder("StorageKey") }
    }
}
