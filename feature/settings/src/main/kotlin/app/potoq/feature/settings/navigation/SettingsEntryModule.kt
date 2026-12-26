package app.potoq.feature.settings.navigation

import app.potoq.core.navigation.AnalysisFoldersKey
import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.NetworkLogKey
import app.potoq.core.navigation.Navigator
import app.potoq.core.navigation.PrivacyKey
import app.potoq.core.navigation.SettingsKey
import app.potoq.core.navigation.StorageKey
import app.potoq.feature.settings.AnalysisFoldersScreen
import app.potoq.feature.settings.NetworkLogScreen
import app.potoq.feature.settings.PrivacyScreen
import app.potoq.feature.settings.SettingsNav
import app.potoq.feature.settings.SettingsScreen
import app.potoq.feature.settings.StorageScreen
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ActivityRetainedComponent
import dagger.multibindings.IntoSet

/** SC-14 설정 · 개인정보 · 네트워크 사용 기록 · 저장 공간 · 분석할 폴더. */
@Module
@InstallIn(ActivityRetainedComponent::class)
object SettingsEntryModule {
    @Provides
    @IntoSet
    fun entries(): EntryProviderInstaller = EntryProviderInstaller { navigator ->
        val nav = navOf(navigator)
        entry<SettingsKey> { SettingsScreen(nav) }
        entry<PrivacyKey> { PrivacyScreen(nav) }
        entry<NetworkLogKey> { NetworkLogScreen(nav) }
        entry<StorageKey> { StorageScreen(nav) }
        entry<AnalysisFoldersKey> { AnalysisFoldersScreen(nav) }
    }

    private fun navOf(navigator: Navigator) = SettingsNav(
        back = { navigator.goBack() },
        openPrivacy = { navigator.navigate(PrivacyKey) },
        openNetworkLog = { navigator.navigate(NetworkLogKey) },
        openStorage = { navigator.navigate(StorageKey) },
        openAnalysisFolders = { navigator.navigate(AnalysisFoldersKey) },
    )
}
