package app.potoq.core.analysis.stage

import app.potoq.core.analysis.api.AnalysisStage
import app.potoq.core.analysis.api.PostBatchStage
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** 코어 A 분석 단계 등록(AnalysisStage.kt 규칙). */
@Module
@InstallIn(SingletonComponent::class)
internal abstract class StageModule {
    @Binds @IntoSet abstract fun embed(s: EmbedStage): AnalysisStage
    @Binds @IntoSet abstract fun quality(s: QualityStage): AnalysisStage
    @Binds @IntoSet abstract fun ocr(s: OcrStage): AnalysisStage
    @Binds @IntoSet abstract fun classify(s: ClassifyStage): AnalysisStage
    @Binds @IntoSet abstract fun cleanupGroups(s: CleanupGroupsStage): PostBatchStage
    @Binds @IntoSet abstract fun placeClusters(s: PlaceClusterStage): PostBatchStage
}
