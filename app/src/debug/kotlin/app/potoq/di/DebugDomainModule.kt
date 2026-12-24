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
import app.potoq.core.testing.fake.FakeLibraryRepository
import app.potoq.core.testing.fake.FakeMediaActions
import app.potoq.core.testing.fake.FakeTrashRepository
import app.potoq.core.testing.fake.FakeViewerRepository
import app.potoq.core.testing.fake.FakeSearchRepository
import app.potoq.core.testing.fake.FakeSimilarRepository
import app.potoq.core.testing.fake.FakeAlbumRepository
import app.potoq.core.testing.fake.FakePlaceRepository
import app.potoq.core.testing.fake.FakeBasketRepository
import app.potoq.core.testing.fake.FakeCleanupRepository
import app.potoq.core.testing.fake.FakeAnalysisRepository
import app.potoq.core.testing.fake.FakeModelRepository
import app.potoq.core.testing.fake.FakeFeatureAvailability
import app.potoq.core.testing.fake.FakeNetworkLogRepository
import app.potoq.core.testing.fake.FakeSettingsRepository
import app.potoq.core.testing.fake.FakeStorageRepository
import app.potoq.core.testing.fake.FakePermissionState
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.Optional
import javax.inject.Provider
import javax.inject.Singleton

/** 디버그 빌드 바인딩: 인터페이스마다 [BindingSelector] 가 실제/가짜를 고른다(디버그 메뉴, 앱 재시작 후 적용). */
@Module
@InstallIn(SingletonComponent::class)
object DebugDomainModule {

    @Provides
    @Singleton
    fun libraryRepository(selector: BindingSelector, @RealImpl real: Optional<LibraryRepository>, fake: Provider<FakeLibraryRepository>): LibraryRepository =
        selector.pick("LibraryRepository", real, fake)

    @Provides
    @Singleton
    fun mediaActions(selector: BindingSelector, @RealImpl real: Optional<MediaActions>, fake: Provider<FakeMediaActions>): MediaActions =
        selector.pick("MediaActions", real, fake)

    @Provides
    @Singleton
    fun trashRepository(selector: BindingSelector, @RealImpl real: Optional<TrashRepository>, fake: Provider<FakeTrashRepository>): TrashRepository =
        selector.pick("TrashRepository", real, fake)

    @Provides
    @Singleton
    fun viewerRepository(selector: BindingSelector, @RealImpl real: Optional<ViewerRepository>, fake: Provider<FakeViewerRepository>): ViewerRepository =
        selector.pick("ViewerRepository", real, fake)

    @Provides
    @Singleton
    fun searchRepository(selector: BindingSelector, @RealImpl real: Optional<SearchRepository>, fake: Provider<FakeSearchRepository>): SearchRepository =
        selector.pick("SearchRepository", real, fake)

    @Provides
    @Singleton
    fun similarRepository(selector: BindingSelector, @RealImpl real: Optional<SimilarRepository>, fake: Provider<FakeSimilarRepository>): SimilarRepository =
        selector.pick("SimilarRepository", real, fake)

    @Provides
    @Singleton
    fun albumRepository(selector: BindingSelector, @RealImpl real: Optional<AlbumRepository>, fake: Provider<FakeAlbumRepository>): AlbumRepository =
        selector.pick("AlbumRepository", real, fake)

    @Provides
    @Singleton
    fun placeRepository(selector: BindingSelector, @RealImpl real: Optional<PlaceRepository>, fake: Provider<FakePlaceRepository>): PlaceRepository =
        selector.pick("PlaceRepository", real, fake)

    @Provides
    @Singleton
    fun basketRepository(selector: BindingSelector, @RealImpl real: Optional<BasketRepository>, fake: Provider<FakeBasketRepository>): BasketRepository =
        selector.pick("BasketRepository", real, fake)

    @Provides
    @Singleton
    fun cleanupRepository(selector: BindingSelector, @RealImpl real: Optional<CleanupRepository>, fake: Provider<FakeCleanupRepository>): CleanupRepository =
        selector.pick("CleanupRepository", real, fake)

    @Provides
    @Singleton
    fun analysisRepository(selector: BindingSelector, @RealImpl real: Optional<AnalysisRepository>, fake: Provider<FakeAnalysisRepository>): AnalysisRepository =
        selector.pick("AnalysisRepository", real, fake)

    @Provides
    @Singleton
    fun modelRepository(selector: BindingSelector, @RealImpl real: Optional<ModelRepository>, fake: Provider<FakeModelRepository>): ModelRepository =
        selector.pick("ModelRepository", real, fake)

    @Provides
    @Singleton
    fun featureAvailability(selector: BindingSelector, @RealImpl real: Optional<FeatureAvailability>, fake: Provider<FakeFeatureAvailability>): FeatureAvailability =
        selector.pick("FeatureAvailability", real, fake)

    @Provides
    @Singleton
    fun networkLogRepository(selector: BindingSelector, @RealImpl real: Optional<NetworkLogRepository>, fake: Provider<FakeNetworkLogRepository>): NetworkLogRepository =
        selector.pick("NetworkLogRepository", real, fake)

    @Provides
    @Singleton
    fun settingsRepository(selector: BindingSelector, @RealImpl real: Optional<SettingsRepository>, fake: Provider<FakeSettingsRepository>): SettingsRepository =
        selector.pick("SettingsRepository", real, fake)

    @Provides
    @Singleton
    fun storageRepository(selector: BindingSelector, @RealImpl real: Optional<StorageRepository>, fake: Provider<FakeStorageRepository>): StorageRepository =
        selector.pick("StorageRepository", real, fake)

    @Provides
    @Singleton
    fun permissionState(selector: BindingSelector, @RealImpl real: Optional<PermissionState>, fake: Provider<FakePermissionState>): PermissionState =
        selector.pick("PermissionState", real, fake)
}
