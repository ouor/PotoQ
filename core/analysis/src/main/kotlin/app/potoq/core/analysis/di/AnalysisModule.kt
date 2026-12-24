package app.potoq.core.analysis.di

import app.potoq.core.analysis.api.AnalysisStage
import app.potoq.core.analysis.api.PostBatchStage
import app.potoq.core.analysis.engine.AnalysisLedger
import app.potoq.core.analysis.engine.RoomAnalysisLedger
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds

/** 단계는 코어 A 가 `stage` 패키지에서 @IntoSet 으로 넣는다. 없어도(빈 집합) 엔진은 돈다. */
@Module
@InstallIn(SingletonComponent::class)
internal abstract class AnalysisModule {
    @Multibinds
    abstract fun stages(): Set<AnalysisStage>

    @Multibinds
    abstract fun postStages(): Set<PostBatchStage>

    @Binds
    abstract fun ledger(impl: RoomAnalysisLedger): AnalysisLedger
}
