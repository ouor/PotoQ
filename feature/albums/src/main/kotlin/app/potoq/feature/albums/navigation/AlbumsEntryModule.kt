package app.potoq.feature.albums.navigation

import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.AlbumsKey
import app.potoq.core.navigation.AlbumDetailKey
import app.potoq.core.navigation.PlaceSuggestionKey
import app.potoq.core.navigation.TrashKey
import app.potoq.core.ui.M0Placeholder
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ActivityRetainedComponent
import dagger.multibindings.IntoSet

/** albums 화면 등록(ADR-0011). M0: 빈 화면. */
@Module
@InstallIn(ActivityRetainedComponent::class)
object AlbumsEntryModule {
    @Provides
    @IntoSet
    fun entries(): EntryProviderInstaller = EntryProviderInstaller { _ ->
        entry<AlbumsKey> { M0Placeholder("AlbumsKey") }
        entry<AlbumDetailKey> { M0Placeholder("AlbumDetailKey") }
        entry<PlaceSuggestionKey> { M0Placeholder("PlaceSuggestionKey") }
        entry<TrashKey> { M0Placeholder("TrashKey") }
    }
}
