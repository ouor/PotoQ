package app.potoq.core.data.platform

import app.potoq.core.common.di.RealImpl
import app.potoq.core.analysis.api.AnalysisPolicyStore
import app.potoq.core.analysis.api.PostBatchStage
import app.potoq.core.domain.AnalysisRepository
import app.potoq.core.domain.FeatureAvailability
import app.potoq.core.domain.ModelRepository
import app.potoq.core.domain.NetworkLogRepository
import app.potoq.core.domain.SettingsRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** 코어 C 담당 리포지토리의 실제 구현 등록(모델 받기, 네트워크 기록, 설정, 분석). */
@Module
@InstallIn(SingletonComponent::class)
internal abstract class PlatformBindings {
    @Binds
    @RealImpl
    abstract fun model(impl: RealModelRepository): ModelRepository

    @Binds
    @RealImpl
    abstract fun networkLog(impl: RealNetworkLogRepository): NetworkLogRepository

    @Binds
    @RealImpl
    abstract fun settings(impl: RealSettingsRepository): SettingsRepository

    @Binds
    @RealImpl
    abstract fun analysis(impl: RealAnalysisRepository): AnalysisRepository

    @Binds
    @RealImpl
    abstract fun features(impl: RealFeatureAvailability): FeatureAvailability

    @Binds
    abstract fun analysisPolicy(impl: SettingsAnalysisPolicyStore): AnalysisPolicyStore

    @Binds
    @IntoSet
    abstract fun smartAlbums(impl: SmartAlbumPostBatch): PostBatchStage
}
