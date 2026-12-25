package app.potoq.core.analysis.stage

import app.potoq.core.analysis.api.AnalysisStage
import app.potoq.core.analysis.api.PendingMedia
import app.potoq.core.analysis.api.PerformanceProfile
import app.potoq.core.analysis.api.StageId
import app.potoq.core.analysis.api.StageInput
import app.potoq.core.analysis.api.StageOutcome
import app.potoq.core.analysis.api.StageReadiness
import app.potoq.core.database.CategoryCodes
import app.potoq.core.database.index.CategoryValues
import app.potoq.core.database.index.IndexDao
import app.potoq.core.index.classify.CategoryRules
import app.potoq.core.index.classify.ClassifyInput
import app.potoq.core.index.classify.PromptBank
import app.potoq.core.index.rank.RankingConfig
import app.potoq.core.index.vector.VectorIndex
import app.potoq.core.media.boundary.DecodeRequest
import app.potoq.core.ml.api.ModelStatus
import app.potoq.core.model.ComputeBackend
import app.potoq.core.model.MediaKind
import javax.inject.Inject

/**
 * 자동 분류 5종(A-03): 이미지 벡터 × 분류 프롬프트 + 규칙(스크린샷·앱 이름·OCR 글자 수). 디코딩 없음.
 * 사용자 수정(`category_override`)은 다른 표라 여기서 덮어쓰지 않는다.
 */
class ClassifyStage @Inject constructor(
    private val dao: IndexDao,
    private val index: VectorIndex,
    private val prompts: PromptBank,
    private val model: ModelStatus,
    private val buffer: FeatureBuffer,
) : AnalysisStage {
    private val meter = StageMeter("classify")
    override val id = StageId.CLASSIFY
    override val version get() = StageVersions.classify(model.bundleKey)
    override val order = 40
    override val dependsOn = setOf(StageId.EMBED, StageId.OCR)
    private val cfg = RankingConfig()
    private val rules = CategoryRules()

    override fun decodeNeeds(media: PendingMedia): DecodeRequest? = null

    override suspend fun open(profile: PerformanceProfile): StageReadiness {
        prompts.get() ?: return StageReadiness.Unavailable("text model not ready")
        return StageReadiness.Ready(ComputeBackend.CPU)
    }

    override suspend fun process(input: StageInput): StageOutcome = stageCatching(meter) {
        val m = input.media
        if (m.ref.kind == MediaKind.VIDEO) return@stageCatching StageOutcome.NotApplicable
        val v = index.vectors(m.ref.id).firstOrNull() ?: return@stageCatching StageOutcome.Failed(true, "NO_VECTOR")
        val bank = prompts.get() ?: return@stageCatching StageOutcome.Failed(true, "MODEL")
        val chars = dao.ocr(m.ref.id)?.norm?.length ?: 0
        val r = rules.classify(ClassifyInput(m.isScreenshot, m.screenshotApp, chars, bank.categoryProbs(v, cfg)))
        buffer.put(CategoryValues(m.ref.id, r.category?.let(CategoryCodes::of), r.score))
        StageOutcome.Done(ComputeBackend.CPU)
    }

    override suspend fun forget(mediaIds: List<Long>) = Unit // media_features 는 QualityStage.forget 이 비운다

    /** 배치의 품질·분류 값을 한 트랜잭션으로(두 단계가 같은 버퍼라 두 번째 호출은 빈 쓰기). */
    override suspend fun endBatch() {
        buffer.endBatch()
        meter.flush()
    }

    override suspend fun close() = Unit
}
