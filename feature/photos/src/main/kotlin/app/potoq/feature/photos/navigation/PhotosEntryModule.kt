package app.potoq.feature.photos.navigation

import androidx.compose.runtime.remember
import app.potoq.core.model.AlbumId
import app.potoq.core.model.BasicAlbum
import app.potoq.core.model.MediaRefs
import app.potoq.core.model.ViewerContext
import app.potoq.core.navigation.AlbumDetailKey
import app.potoq.core.navigation.CompareKey
import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.PhotosKey
import app.potoq.core.navigation.PickKey
import app.potoq.core.navigation.SearchKey
import app.potoq.core.navigation.SettingsKey
import app.potoq.core.navigation.SimilarKey
import app.potoq.core.navigation.TrashKey
import app.potoq.core.navigation.ViewerKey
import app.potoq.feature.photos.PhotosNav
import app.potoq.feature.photos.PhotosScreen
import dagger.Module
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ActivityRetainedComponent
import dagger.multibindings.IntoSet

@Module
@InstallIn(ActivityRetainedComponent::class)
object PhotosEntryModule {
    @Provides
    @IntoSet
    fun entries(): EntryProviderInstaller = EntryProviderInstaller { navigator ->
        entry<PhotosKey> {
            PhotosScreen(
                PhotosNav(
                    openViewer = { filter, ref -> navigator.navigate(ViewerKey(ViewerContext.Timeline(filter, ref).encode())) },
                    openSearch = { navigator.navigate(SearchKey) },
                    openSettings = { navigator.navigate(SettingsKey) },
                    openAnalysisSettings = { navigator.navigate(SettingsKey) },
                    openTrash = { navigator.navigate(TrashKey) },
                    openArchive = { navigator.navigate(AlbumDetailKey(AlbumId.Basic(BasicAlbum.ARCHIVE).encode())) },
                    openSimilar = { navigator.navigate(SimilarKey(MediaRefs.encode(it))) },
                    openCompare = { navigator.navigate(CompareKey(MediaRefs.encode(it))) },
                    openDayPick = { navigator.navigate(PickKey(PickKey.DAY, it)) },
                    scrollToTop = remember(navigator) { navigator.tabSignals.filter { it == PhotosKey }.map { } },
                ),
            )
        }
    }
}
