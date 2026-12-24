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
import dagger.BindsOptionalOf
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * 도메인 인터페이스의 실제 구현은 선택적이다(`:core:data` 가 준비된 것만 `@Binds @RealImpl` 로 등록).
 * 빌드 유형별 모듈이 이 Optional 을 받아 최종 바인딩을 정한다:
 * - debug: `DebugDomainModule` — 디버그 메뉴 설정대로 실제/가짜(`:core:testing`).
 * - release: `ReleaseDomainModule` — 실제 구현만(가짜 코드는 APK 에 없다).
 */
@Module
@InstallIn(SingletonComponent::class)
interface RealImplDeclarations {
    @BindsOptionalOf @RealImpl fun libraryRepository(): LibraryRepository
    @BindsOptionalOf @RealImpl fun mediaActions(): MediaActions
    @BindsOptionalOf @RealImpl fun trashRepository(): TrashRepository
    @BindsOptionalOf @RealImpl fun viewerRepository(): ViewerRepository
    @BindsOptionalOf @RealImpl fun searchRepository(): SearchRepository
    @BindsOptionalOf @RealImpl fun similarRepository(): SimilarRepository
    @BindsOptionalOf @RealImpl fun albumRepository(): AlbumRepository
    @BindsOptionalOf @RealImpl fun placeRepository(): PlaceRepository
    @BindsOptionalOf @RealImpl fun basketRepository(): BasketRepository
    @BindsOptionalOf @RealImpl fun cleanupRepository(): CleanupRepository
    @BindsOptionalOf @RealImpl fun analysisRepository(): AnalysisRepository
    @BindsOptionalOf @RealImpl fun modelRepository(): ModelRepository
    @BindsOptionalOf @RealImpl fun featureAvailability(): FeatureAvailability
    @BindsOptionalOf @RealImpl fun networkLogRepository(): NetworkLogRepository
    @BindsOptionalOf @RealImpl fun settingsRepository(): SettingsRepository
    @BindsOptionalOf @RealImpl fun storageRepository(): StorageRepository
    @BindsOptionalOf @RealImpl fun permissionState(): PermissionState
}
