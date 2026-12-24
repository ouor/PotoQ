package app.potoq.feature.search.navigation

import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.SearchKey
import app.potoq.core.navigation.SearchResultsKey
import app.potoq.core.ui.M0Placeholder
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ActivityRetainedComponent
import dagger.multibindings.IntoSet

/** search 화면 등록(ADR-0011). M0: 빈 화면. */
@Module
@InstallIn(ActivityRetainedComponent::class)
object SearchEntryModule {
    @Provides
    @IntoSet
    fun entries(): EntryProviderInstaller = EntryProviderInstaller { _ ->
        entry<SearchKey> { M0Placeholder("SearchKey") }
        entry<SearchResultsKey> { M0Placeholder("SearchResultsKey") }
    }
}
