package app.potoq.core.data.di

import app.potoq.core.common.di.RealImpl
import app.potoq.core.data.album.PlaceAlbumPostBatch
import app.potoq.core.data.album.RealAlbumRepository
import app.potoq.core.data.album.RealPlaceRepository
import app.potoq.core.analysis.api.PostBatchStage
import app.potoq.core.domain.PlaceRepository
import dagger.multibindings.IntoSet
import app.potoq.core.data.basket.RealBasketRepository
import app.potoq.core.domain.AlbumRepository
import app.potoq.core.domain.BasketRepository
import app.potoq.core.domain.PermissionState
import app.potoq.core.domain.StorageRepository
import app.potoq.core.data.system.RealPermissionState
import app.potoq.core.data.system.RealStorageRepository
import app.potoq.core.data.library.RealLibraryRepository
import app.potoq.core.data.media.RealMediaActions
import app.potoq.core.data.media.RealTrashRepository
import app.potoq.core.domain.LibraryRepository
import app.potoq.core.domain.MediaActions
import app.potoq.core.domain.TrashRepository
import app.potoq.core.domain.ViewerRepository
import app.potoq.core.data.viewer.RealViewerRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** 코어 B(미디어·라이브러리) 실제 구현 바인딩. 다른 코어는 자기 파일에 바인딩을 둔다(충돌 방지). */
@Module
@InstallIn(SingletonComponent::class)
interface MediaLibraryBindings {
    @Binds @RealImpl fun library(impl: RealLibraryRepository): LibraryRepository
    @Binds @RealImpl fun mediaActions(impl: RealMediaActions): MediaActions
    @Binds @RealImpl fun trash(impl: RealTrashRepository): TrashRepository
    @Binds @RealImpl fun viewer(impl: RealViewerRepository): ViewerRepository
    @Binds @RealImpl fun albums(impl: RealAlbumRepository): AlbumRepository
    @Binds @RealImpl fun basket(impl: RealBasketRepository): BasketRepository
    @Binds @RealImpl fun places(impl: RealPlaceRepository): PlaceRepository
    @Binds @IntoSet fun placeAlbums(impl: PlaceAlbumPostBatch): PostBatchStage
    @Binds @RealImpl fun permissions(impl: RealPermissionState): PermissionState
    @Binds @RealImpl fun storage(impl: RealStorageRepository): StorageRepository
}
