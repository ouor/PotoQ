package app.potoq.core.analysis.stage

import app.potoq.core.analysis.api.AnalysisStage
import app.potoq.core.analysis.api.PendingMedia
import app.potoq.core.analysis.api.PerformanceProfile
import app.potoq.core.analysis.api.StageId
import app.potoq.core.analysis.api.StageInput
import app.potoq.core.analysis.api.StageOutcome
import app.potoq.core.analysis.api.StageReadiness
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.database.index.IndexDao
import app.potoq.core.index.vector.VectorIndex
import app.potoq.core.media.boundary.DecodeRequest
import app.potoq.core.ml.api.HtpPerfMode
import app.potoq.core.ml.api.ImageEmbedder
import app.potoq.core.ml.api.ModelStatus
import app.potoq.core.model.MediaKind
import javax.inject.Inject

/**
 * 이미지 임베딩(SigLIP2) → 벡터 색인. 동영상은 대표 장면마다 한 벡터(검색 때 최댓값).
 * 넓은 파노라마는 찌그러뜨린 벡터 + 조각 벡터([PanoramaTiles]). 첫 벡터는 언제나 사진 전체(대표).
 */
class EmbedStage @Inject constructor(
    private val embedder: ImageEmbedder,
    private val model: ModelStatus,
    private val index: VectorIndex,
    private val dao: IndexDao,
    private val journal: EmbedJournal,
    private val panoramaBackfill: PanoramaBackfill,
) : AnalysisStage {
    private val meter = StageMeter("embed")
    override val id = StageId.EMBED
    /** 모델 묶음이 바뀌면 다시(리뷰 M6). */
    override val version get() = StageVersions.embed(model.bundleKey)
    override val order = 10
    override val dependsOn = emptySet<StageId>()

    @Volatile private var mode = HtpPerfMode.POWER_SAVER

    override fun decodeNeeds(media: PendingMedia) =
        if (media.ref.kind != MediaKind.VIDEO && PanoramaTiles.isPanorama(media.width, media.height)) {
            DecodeRequest(embed = true, detailMaxSide = PanoramaTiles.detailMaxSide(media.width, media.height))
        } else {
            DecodeRequest(embed = true)
        }

    override suspend fun open(profile: PerformanceProfile): StageReadiness {
        mode = profile.perfMode()
        val backend = embedder.openImage() ?: return StageReadiness.Unavailable("image model not ready")
        panoramaBackfill.runOnce(version)
        return StageReadiness.Ready(backend)
    }

    override suspend fun process(input: StageInput): StageOutcome = stageCatching(meter) {
        val bitmaps = listOfNotNull(input.image?.embed).ifEmpty { input.frames.mapNotNull { it.image.embed } }
        if (bitmaps.isEmpty()) return@stageCatching StageOutcome.Failed(false, "NO_BITMAP")
        val detail = input.image?.detail
        val tiles = if (input.image?.embed != null && detail != null && PanoramaTiles.isPanorama(detail.width, detail.height)) {
            PanoramaTiles.tiles(detail)
        } else {
            emptyList()
        }
        val vectors = (try {
            embedder.embedImages(bitmaps + tiles, mode) ?: return@stageCatching StageOutcome.Failed(true, "MODEL")
        } finally {
            tiles.forEach { if (it !== detail) it.recycle() }
        }).let { all -> all.take(bitmaps.size) + all.drop(bitmaps.size).map(PanoramaTiles::weighted) }
        if (tiles.isNotEmpty()) PotoqLog.d(TAG) { "embed panorama id=${input.media.ref.id} tiles=${tiles.size}" }
        val backend = embedder.openImage() ?: return@stageCatching StageOutcome.Failed(true, "MODEL")
        index.put(input.media.ref.id, vectors, backend)
        journal.add(input.media.ref.id)
        StageOutcome.Done(backend)
    }

    /**
     * 벡터와 그 사진이 든 정리 묶음(외래 키 없는 best_media_id 포함)을 지운다. 묶음은 다음 배치 후처리가 다시 만든다.
     * 지워지는 중복 묶음의 남은 구성원은 씨앗으로 남긴다(다음 후처리가 그 사진들끼리 다시 묶는다).
     */
    override suspend fun forget(mediaIds: List<Long>) {
        val gone = mediaIds.toSet()
        val partners = mediaIds.chunked(450).flatMap { chunk ->
            val groups = dao.groupIdsContaining(IndexDao.GROUP_DUPLICATE, chunk)
            if (groups.isEmpty()) emptyList() else groups.chunked(900).flatMap { dao.memberIdsOf(it) }
        }.filterNot { it in gone }
        index.forget(mediaIds)
        journal.remove(mediaIds)
        mediaIds.chunked(450).forEach { dao.deleteGroupsWith(it) }
        partners.forEach(journal::add)
    }

    override suspend fun endBatch() = meter.flush()

    override suspend fun close() = embedder.closeImage()

    private companion object {
        const val TAG = "Analysis"
    }
}
