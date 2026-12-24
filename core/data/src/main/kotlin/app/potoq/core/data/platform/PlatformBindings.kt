package app.potoq.core.data.platform

import app.potoq.core.common.di.RealImpl
import app.potoq.core.domain.ModelRepository
import app.potoq.core.domain.NetworkLogRepository
import app.potoq.core.domain.SettingsRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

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
}
