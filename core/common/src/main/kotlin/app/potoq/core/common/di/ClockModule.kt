package app.potoq.core.common.di

import app.potoq.core.common.time.Clock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** 시스템 시각. 테스트는 [Clock] 을 직접 넘긴다. */
@Module
@InstallIn(SingletonComponent::class)
object ClockModule {
    @Provides
    fun clock(): Clock = Clock.SYSTEM
}
