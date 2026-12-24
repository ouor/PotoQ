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
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.Optional

/**
 * 릴리스 빌드 바인딩: 실제 구현만. 아직 `:core:data` 에 구현이 없는 인터페이스를 주입하면
 * 그 시점에 [NotImplementedError] 로 실패한다(M0~M3 개발 중 상태, 출시 전 전부 채워진다).
 */
@Module
@InstallIn(SingletonComponent::class)
object ReleaseDomainModule {

    @Provides
    fun libraryRepository(@RealImpl real: Optional<LibraryRepository>): LibraryRepository = real.orElseThrow { NotImplementedError("LibraryRepository: :core:data 실제 구현 없음") }

    @Provides
    fun mediaActions(@RealImpl real: Optional<MediaActions>): MediaActions = real.orElseThrow { NotImplementedError("MediaActions: :core:data 실제 구현 없음") }

    @Provides
    fun trashRepository(@RealImpl real: Optional<TrashRepository>): TrashRepository = real.orElseThrow { NotImplementedError("TrashRepository: :core:data 실제 구현 없음") }

    @Provides
    fun viewerRepository(@RealImpl real: Optional<ViewerRepository>): ViewerRepository = real.orElseThrow { NotImplementedError("ViewerRepository: :core:data 실제 구현 없음") }

    @Provides
    fun searchRepository(@RealImpl real: Optional<SearchRepository>): SearchRepository = real.orElseThrow { NotImplementedError("SearchRepository: :core:data 실제 구현 없음") }

    @Provides
    fun similarRepository(@RealImpl real: Optional<SimilarRepository>): SimilarRepository = real.orElseThrow { NotImplementedError("SimilarRepository: :core:data 실제 구현 없음") }

    @Provides
    fun albumRepository(@RealImpl real: Optional<AlbumRepository>): AlbumRepository = real.orElseThrow { NotImplementedError("AlbumRepository: :core:data 실제 구현 없음") }

    @Provides
    fun placeRepository(@RealImpl real: Optional<PlaceRepository>): PlaceRepository = real.orElseThrow { NotImplementedError("PlaceRepository: :core:data 실제 구현 없음") }

    @Provides
    fun basketRepository(@RealImpl real: Optional<BasketRepository>): BasketRepository = real.orElseThrow { NotImplementedError("BasketRepository: :core:data 실제 구현 없음") }

    @Provides
    fun cleanupRepository(@RealImpl real: Optional<CleanupRepository>): CleanupRepository = real.orElseThrow { NotImplementedError("CleanupRepository: :core:data 실제 구현 없음") }

    @Provides
    fun analysisRepository(@RealImpl real: Optional<AnalysisRepository>): AnalysisRepository = real.orElseThrow { NotImplementedError("AnalysisRepository: :core:data 실제 구현 없음") }

    @Provides
    fun modelRepository(@RealImpl real: Optional<ModelRepository>): ModelRepository = real.orElseThrow { NotImplementedError("ModelRepository: :core:data 실제 구현 없음") }

    @Provides
    fun featureAvailability(@RealImpl real: Optional<FeatureAvailability>): FeatureAvailability = real.orElseThrow { NotImplementedError("FeatureAvailability: :core:data 실제 구현 없음") }

    @Provides
    fun networkLogRepository(@RealImpl real: Optional<NetworkLogRepository>): NetworkLogRepository = real.orElseThrow { NotImplementedError("NetworkLogRepository: :core:data 실제 구현 없음") }

    @Provides
    fun settingsRepository(@RealImpl real: Optional<SettingsRepository>): SettingsRepository = real.orElseThrow { NotImplementedError("SettingsRepository: :core:data 실제 구현 없음") }

    @Provides
    fun storageRepository(@RealImpl real: Optional<StorageRepository>): StorageRepository = real.orElseThrow { NotImplementedError("StorageRepository: :core:data 실제 구현 없음") }

    @Provides
    fun permissionState(@RealImpl real: Optional<PermissionState>): PermissionState = real.orElseThrow { NotImplementedError("PermissionState: :core:data 실제 구현 없음") }
}
