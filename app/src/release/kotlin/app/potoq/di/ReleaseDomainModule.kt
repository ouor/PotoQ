package app.potoq.di

import app.potoq.core.common.di.RealImpl
import app.potoq.core.domain.LibraryRepository
import app.potoq.core.domain.MediaActions
import app.potoq.core.domain.TrashRepository
import app.potoq.core.domain.ViewerRepository
import app.potoq.core.domain.SearchRepository
import app.potoq.core.domain.SimilarRepository
import app.potoq.core.domain.AlbumRepository
import app.potoq.core.domain.PlaceRepository
import app.potoq.core.domain.BasketRepository
import app.potoq.core.domain.CleanupRepository
import app.potoq.core.domain.AnalysisRepository
import app.potoq.core.domain.ModelRepository
import app.potoq.core.domain.FeatureAvailability
import app.potoq.core.domain.NetworkLogRepository
import app.potoq.core.domain.SettingsRepository
import app.potoq.core.domain.StorageRepository
import app.potoq.core.domain.PermissionState
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * 릴리스 빌드 바인딩: `:core:data` 의 실제 구현(`@RealImpl`)을 그대로 쓴다. 가짜 코드는 APK 에 없다.
 * 구현이 빠지면 Dagger 가 빌드에서 실패한다(아키텍처 리뷰 M6). 스코프는 실제 구현 쪽(@Singleton)을 따른다.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class ReleaseDomainModule {
    @Binds
    abstract fun libraryRepository(@RealImpl real: LibraryRepository): LibraryRepository

    @Binds
    abstract fun mediaActions(@RealImpl real: MediaActions): MediaActions

    @Binds
    abstract fun trashRepository(@RealImpl real: TrashRepository): TrashRepository

    @Binds
    abstract fun viewerRepository(@RealImpl real: ViewerRepository): ViewerRepository

    @Binds
    abstract fun searchRepository(@RealImpl real: SearchRepository): SearchRepository

    @Binds
    abstract fun similarRepository(@RealImpl real: SimilarRepository): SimilarRepository

    @Binds
    abstract fun albumRepository(@RealImpl real: AlbumRepository): AlbumRepository

    @Binds
    abstract fun placeRepository(@RealImpl real: PlaceRepository): PlaceRepository

    @Binds
    abstract fun basketRepository(@RealImpl real: BasketRepository): BasketRepository

    @Binds
    abstract fun cleanupRepository(@RealImpl real: CleanupRepository): CleanupRepository

    @Binds
    abstract fun analysisRepository(@RealImpl real: AnalysisRepository): AnalysisRepository

    @Binds
    abstract fun modelRepository(@RealImpl real: ModelRepository): ModelRepository

    @Binds
    abstract fun featureAvailability(@RealImpl real: FeatureAvailability): FeatureAvailability

    @Binds
    abstract fun networkLogRepository(@RealImpl real: NetworkLogRepository): NetworkLogRepository

    @Binds
    abstract fun settingsRepository(@RealImpl real: SettingsRepository): SettingsRepository

    @Binds
    abstract fun storageRepository(@RealImpl real: StorageRepository): StorageRepository

    @Binds
    abstract fun permissionState(@RealImpl real: PermissionState): PermissionState
}
