package app.potoq.di

import app.potoq.core.common.diag.DiagCommand
import app.potoq.core.common.diag.DiagStateSection
import app.potoq.core.common.diag.UsageLog
import app.potoq.debug.diag.AppStateSection
import app.potoq.debug.diag.DiagDb
import app.potoq.debug.diag.FakeCommand
import app.potoq.debug.diag.LogCommand
import app.potoq.debug.diag.StateCommand
import app.potoq.debug.diag.UsageCommand
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import dagger.multibindings.Multibinds

/**
 * 디버그 진단 틀(ADR-0012): 사용 기록은 diag.db, 명령·상태 단락은 집합. 다른 모듈은 자기 `src/debug` 에서
 * `@IntoSet DiagCommand` / `@IntoSet DiagStateSection` 을 더한다. 릴리스·벤치마크에는 이 모듈이 없다.
 */
@Module
@InstallIn(SingletonComponent::class)
internal abstract class DebugDiagModule {
    @Multibinds abstract fun commands(): Set<DiagCommand>

    @Multibinds abstract fun sections(): Set<DiagStateSection>

    @Binds abstract fun usageLog(db: DiagDb): UsageLog

    @Binds @IntoSet abstract fun usage(c: UsageCommand): DiagCommand

    @Binds @IntoSet abstract fun state(c: StateCommand): DiagCommand

    @Binds @IntoSet abstract fun log(c: LogCommand): DiagCommand

    @Binds @IntoSet abstract fun fake(c: FakeCommand): DiagCommand

    @Binds @IntoSet abstract fun appState(s: AppStateSection): DiagStateSection
}
