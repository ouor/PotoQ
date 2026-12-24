package app.potoq.feature.photos.navigation

import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.core.navigation.PhotosKey
import app.potoq.feature.photos.PhotosScreen
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ActivityRetainedComponent
import dagger.multibindings.IntoSet

@Module
@InstallIn(ActivityRetainedComponent::class)
object PhotosEntryModule {
    @Provides
    @IntoSet
    fun entries(): EntryProviderInstaller = EntryProviderInstaller { _ ->
        entry<PhotosKey> { PhotosScreen() }
    }
}
