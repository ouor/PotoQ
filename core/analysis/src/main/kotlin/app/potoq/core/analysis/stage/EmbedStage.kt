package app.potoq.core.analysis.stage

import app.potoq.core.analysis.api.AnalysisStage
import app.potoq.core.analysis.api.PendingMedia
import app.potoq.core.analysis.api.PerformanceProfile
import app.potoq.core.analysis.api.StageId
import app.potoq.core.analysis.api.StageInput
import app.potoq.core.analysis.api.StageOutcome
import app.potoq.core.analysis.api.StageReadiness
import app.potoq.core.database.index.IndexDao
import app.potoq.core.index.vector.VectorIndex
import app.potoq.core.media.boundary.DecodeRequest
import app.potoq.core.ml.runtime.HtpPerfMode
import app.potoq.core.ml.runtime.ModelRuntime
import javax.inject.Inject

/** 이미지 임베딩(SigLIP2) → 벡터 색인. 동영상은 대표 장면마다 한 벡터(검색 때 최댓값). */
class EmbedStage @Inject constructor(
    private val runtime: ModelRuntime,
    private val index: VectorIndex,
    private val dao: IndexDao,
) : AnalysisStage {
    override val id = StageId.EMBED
    override val version = 1
    override val order = 10
    override val dependsOn = emptySet<StageId>()

    @Volatile private var mode = HtpPerfMode.POWER_SAVER

    override fun decodeNeeds(media: PendingMedia) = DecodeRequest(embed = true)

    override suspend fun open(profile: PerformanceProfile): StageReadiness {
        mode = profile.perfMode()
        val enc = runtime.image() ?: return StageReadiness.Unavailable("image model not ready")
        return StageReadiness.Ready(enc.backend)
    }

    override suspend fun process(input: StageInput): StageOutcome = stageCatching {
        val enc = runtime.image() ?: return@stageCatching StageOutcome.Failed(true, "MODEL")
        val bitmaps = listOfNotNull(input.image?.embed).ifEmpty { input.frames.mapNotNull { it.image.embed } }
        if (bitmaps.isEmpty()) return@stageCatching StageOutcome.Failed(false, "NO_BITMAP")
        val cfg = runtime.runConfig(mode)
        val vectors = runtime.run { bitmaps.map { enc.embed(it, cfg) } }
        index.put(input.media.ref.id, vectors, enc.backend)
        StageOutcome.Done(enc.backend)
    }

    /** 벡터와 그 사진이 든 정리 묶음(외래 키 없는 best_media_id 포함)을 지운다. 묶음은 다음 배치 후처리가 다시 만든다. */
    override suspend fun forget(mediaIds: List<Long>) {
        index.forget(mediaIds)
        mediaIds.chunked(450).forEach { dao.deleteGroupsWith(it) }
    }

    override suspend fun close() = runtime.close(setOf(ModelRuntime.FAMILY_IMAGE))
}
