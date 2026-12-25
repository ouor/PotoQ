package app.potoq.core.analysis.stage

import android.graphics.Bitmap
import app.potoq.core.analysis.api.AnalysisStage
import app.potoq.core.analysis.api.PendingMedia
import app.potoq.core.analysis.api.PerformanceProfile
import app.potoq.core.analysis.api.StageId
import app.potoq.core.analysis.api.StageInput
import app.potoq.core.analysis.api.StageOutcome
import app.potoq.core.analysis.api.StageReadiness
import app.potoq.core.database.index.IndexDao
import app.potoq.core.database.index.QualityValues
import app.potoq.core.index.classify.PromptBank
import app.potoq.core.index.quality.ImageQuality
import app.potoq.core.index.rank.RankingConfig
import app.potoq.core.index.vector.VectorIndex
import app.potoq.core.media.boundary.DecodeRequest
import app.potoq.core.ml.api.ModelStatus
import app.potoq.core.model.ComputeBackend
import javax.inject.Inject

/**
 * 품질(지각 해시·선명도·밝기, ARCHITECTURE 2.5) + 글자성(OCR 대상 선정, 2.4). 디코딩은 OCR 과 같은 960 detail 을 함께 쓴다.
 * 동영상은 가운데 장면으로 품질만(글자성 없음).
 */
class QualityStage @Inject constructor(
    private val dao: IndexDao,
    private val index: VectorIndex,
    private val prompts: PromptBank,
    private val model: ModelStatus,
    private val buffer: FeatureBuffer,
) : AnalysisStage {
    private val meter = StageMeter("quality")
    override val id = StageId.QUALITY
    /** 글자성 프롬프트·모델 묶음·EMBED 가 바뀌면 다시 계산한다. */
    override val version get() = StageVersions.quality(model.bundleKey)
    override val order = 20
    override val dependsOn = setOf(StageId.EMBED)
    private val cfg = RankingConfig()

    override fun decodeNeeds(media: PendingMedia) = DecodeRequest(embed = false, detailMaxSide = DETAIL_SIDE)

    override suspend fun open(profile: PerformanceProfile): StageReadiness {
        prompts.get() ?: return StageReadiness.Unavailable("text model not ready")
        return StageReadiness.Ready(ComputeBackend.CPU)
    }

    override suspend fun process(input: StageInput): StageOutcome = stageCatching(meter) {
        val bmp: Bitmap = input.image?.detail
            ?: input.frames.getOrNull(input.frames.size / 2)?.image?.detail
            ?: return@stageCatching StageOutcome.Failed(false, "NO_BITMAP")
        // OCR 단계가 긴 캡처를 더 크게 받아 가면(최대값으로 합쳐 디코딩) 품질 값이 달라지지 않게 960 으로 맞춘다.
        val long = maxOf(bmp.width, bmp.height)
        val src = if (long <= DETAIL_SIDE) bmp else Bitmap.createScaledBitmap(
            bmp, (bmp.width * DETAIL_SIDE / long).coerceAtLeast(1), (bmp.height * DETAIL_SIDE / long).coerceAtLeast(1), true,
        )
        val px = IntArray(src.width * src.height)
        src.getPixels(px, 0, src.width, 0, 0, src.width, src.height)
        val q = ImageQuality.compute(px, src.width, src.height)
        if (src !== bmp) src.recycle()
        val textScore = if (input.image != null) {
            val v = index.vectors(input.media.ref.id).firstOrNull()
            val bank = prompts.get()
            if (v != null && bank != null) bank.textScore(v, cfg) else null
        } else {
            null
        }
        buffer.put(QualityValues(input.media.ref.id, q.dHash, q.sharpness, q.lumaMean, q.lumaStd, textScore))
        StageOutcome.Done(ComputeBackend.CPU)
    }

    override suspend fun forget(mediaIds: List<Long>) {
        buffer.drop(mediaIds)
        mediaIds.chunked(900).forEach { dao.clearFeatures(it) }
    }

    /** 배치의 품질·분류 값을 한 트랜잭션으로(두 단계가 같은 버퍼라 두 번째 호출은 빈 쓰기). */
    override suspend fun endBatch() {
        buffer.endBatch()
        meter.flush()
    }

    override suspend fun close() = Unit

    companion object {
        const val DETAIL_SIDE = 960
    }
}
