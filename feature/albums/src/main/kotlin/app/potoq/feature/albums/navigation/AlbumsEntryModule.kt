package app.potoq.feature.albums.navigation

import app.potoq.core.model.AlbumId
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.ViewerContext
import app.potoq.core.navigation.AlbumDetailKey
import app.potoq.core.navigation.AlbumsKey
import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.PlaceSuggestionKey
import app.potoq.core.navigation.TrashKey
import app.potoq.core.navigation.ViewerKey
import app.potoq.feature.albums.AlbumDetailNav
import app.potoq.feature.albums.AlbumDetailScreen
import app.potoq.feature.albums.AlbumsNav
import app.potoq.feature.albums.AlbumsScreen
import app.potoq.feature.albums.PlaceSuggestionScreen
import app.potoq.feature.albums.TrashScreen
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ActivityRetainedComponent
import dagger.multibindings.IntoSet

/** SC-07 앨범 탭, SC-08 앨범 상세, SC-13 휴지통. SC-09 장소 제안. */
@Module
@InstallIn(ActivityRetainedComponent::class)
object AlbumsEntryModule {
    @Provides
    @IntoSet
    fun entries(): EntryProviderInstaller = EntryProviderInstaller { navigator ->
        entry<AlbumsKey> {
            AlbumsScreen(
                AlbumsNav(
                    openAlbum = { navigator.navigate(AlbumDetailKey(it.encode())) },
                    openTrash = { navigator.navigate(TrashKey) },
                    openPlaceSuggestions = { navigator.navigate(PlaceSuggestionKey(0L)) },
                ),
            )
        }
        entry<AlbumDetailKey> { key ->
            AlbumDetailScreen(
                albumArg = key.album,
                nav = AlbumDetailNav(
                    back = { navigator.goBack() },
                    openViewer = { id, ref ->
                        val filter = MediaFilter(album = id, includeArchived = true)
                        navigator.navigate(ViewerKey(ViewerContext.Timeline(filter, ref).encode()))
                    },
                ),
            )
        }
        entry<PlaceSuggestionKey> { key -> PlaceSuggestionScreen(key.suggestionId, back = { navigator.goBack() }) }
        entry<TrashKey> {
            TrashScreen(
                back = { navigator.goBack() },
                openViewer = { navigator.navigate(ViewerKey(ViewerContext.Trash(it).encode())) },
            )
        }
    }
}
