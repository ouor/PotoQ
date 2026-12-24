package app.potoq.feature.similar.navigation

import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.SimilarKey
import app.potoq.core.navigation.SimilarExternalKey
import app.potoq.core.navigation.CompareKey
import app.potoq.core.ui.M0Placeholder
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ActivityRetainedComponent
import dagger.multibindings.IntoSet

/** similar 화면 등록(ADR-0011). M0: 빈 화면. */
@Module
@InstallIn(ActivityRetainedComponent::class)
object SimilarEntryModule {
    @Provides
    @IntoSet
    fun entries(): EntryProviderInstaller = EntryProviderInstaller { _ ->
        entry<SimilarKey> { M0Placeholder("SimilarKey") }
        entry<SimilarExternalKey> { M0Placeholder("SimilarExternalKey") }
        entry<CompareKey> { M0Placeholder("CompareKey") }
    }
}
