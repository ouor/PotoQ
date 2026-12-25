package app.potoq.di

import app.potoq.core.common.diag.UsageLog
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** 릴리스·벤치마크: 사용 기록 없음(ADR-0012). 디버그는 `DebugDiagModule` 이 diag.db 구현을 준다. */
@Module
@InstallIn(SingletonComponent::class)
internal object ReleaseDiagModule {
    @Provides
    fun usageLog(): UsageLog = UsageLog.None
}
