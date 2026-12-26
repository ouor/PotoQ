package app.potoq.core.data.platform

import app.potoq.core.analysis.api.AnalysisPolicyStore
import app.potoq.core.analysis.run.AnalysisController
import app.potoq.core.domain.AnalysisRepository
import app.potoq.core.domain.FeatureAvailability
import app.potoq.core.model.AnalysisCoverage
import app.potoq.core.model.AnalysisPolicy
import app.potoq.core.model.AnalysisStatus
import app.potoq.core.model.FeatureState
import app.potoq.core.model.Features
import app.potoq.core.settings.SettingsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject

/** 분석 조건 포트(DOMAIN_API 7.9) ← DataStore. */
internal class SettingsAnalysisPolicyStore @Inject constructor(private val store: SettingsStore) : AnalysisPolicyStore {
    override val policy: Flow<AnalysisPolicy> = store.analysisPolicy

    override suspend fun set(policy: AnalysisPolicy) = store.setAnalysisPolicy(policy)
}

/** 도메인 [AnalysisRepository] ← `:core:analysis` 실행기. */
internal class RealAnalysisRepository @Inject constructor(
    private val controller: AnalysisController,
    private val settings: SettingsStore,
) : AnalysisRepository {
    override fun status(): Flow<AnalysisStatus> = controller.status

    override suspend fun setPolicy(policy: AnalysisPolicy) = controller.setPolicy(policy)

    override suspend fun pause() = controller.setPolicy(AnalysisPolicy.PAUSED)

    override suspend fun resume() = controller.setPolicy(settings.policyBeforePause())

    override suspend fun analyzeAllNow() = controller.setPolicy(AnalysisPolicy.ALL_NOW)

    override suspend fun acknowledgeCompletion() = controller.acknowledgeCompletion()

    override suspend fun clearAll() = controller.clearAll()

    override suspend fun setFolderAnalyzed(bucketId: Long, analyzed: Boolean) = controller.setFolderAnalyzed(bucketId, analyzed)
}

/**
 * 기능별 준비 상태. 모델이 없으면 모두 NEEDS_MODEL. 있으면 범위가 다 찼을 때 READY, 아니면 PARTIAL.
 * 글자 검색은 OCR 범위, 나머지는 의미 분석(임베딩) 범위로 판단한다.
 */
internal class RealFeatureAvailability @Inject constructor(
    private val controller: AnalysisController,
) : FeatureAvailability {
    override fun state(): Flow<Features> =
        combine(controller.modelInstalled, controller.featureCoverage) { installed, (embed, ocr) ->
            val e = AnalysisCoverage(embed.analyzed, embed.total)
            val o = AnalysisCoverage(ocr.analyzed, ocr.total)
            fun of(c: AnalysisCoverage) = when {
                !installed -> FeatureState.NEEDS_MODEL
                c.isComplete -> FeatureState.READY
                else -> FeatureState.PARTIAL
            }
            Features(
                textSearch = of(e),
                ocrSearch = of(o),
                similar = of(e),
                categories = of(e),
                cleanup = of(e),
                coverage = e,
                ocrCoverage = o,
            )
        }.distinctUntilChanged()
}
