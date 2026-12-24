package app.potoq.feature.basket.navigation

import app.potoq.core.model.AlbumId
import app.potoq.core.navigation.AlbumDetailKey
import app.potoq.core.navigation.BasketKey
import app.potoq.core.navigation.EntryProviderInstaller
import app.potoq.feature.basket.BasketNav
import app.potoq.feature.basket.BasketScreen
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ActivityRetainedComponent
import dagger.multibindings.IntoSet

/** basket 화면 등록(ADR-0011). */
@Module
@InstallIn(ActivityRetainedComponent::class)
object BasketEntryModule {
    @Provides
    @IntoSet
    fun entries(): EntryProviderInstaller = EntryProviderInstaller { navigator ->
        entry<BasketKey> {
            BasketScreen(BasketNav(back = navigator::goBack, openAlbum = { navigator.navigate(AlbumDetailKey(AlbumId.Stored(it).encode())) }))
        }
    }
}
