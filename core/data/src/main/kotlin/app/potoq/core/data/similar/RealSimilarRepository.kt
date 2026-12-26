package app.potoq.core.data.similar

import app.potoq.core.common.log.PotoqLog
import app.potoq.core.data.search.SearchCore
import app.potoq.core.database.index.GroupingRow
import app.potoq.core.database.index.IndexQueryDao
import app.potoq.core.database.media.MediaFilterSql
import app.potoq.core.database.media.rawQuery
import app.potoq.core.domain.SimilarRepository
import app.potoq.core.index.rank.SimilarBasis
import app.potoq.core.index.rank.SimilarCandidate
import app.potoq.core.index.rank.SimilarConfig
import app.potoq.core.index.rank.SimilarRanker
import app.potoq.core.index.vector.VectorIndex
import app.potoq.core.media.boundary.DecodeRequest
import app.potoq.core.media.boundary.DecodeResult
import app.potoq.core.media.boundary.MediaDecoder
import app.potoq.core.ml.api.HtpPerfMode
import app.potoq.core.ml.api.ImageEmbedder
import app.potoq.core.ml.api.Priority
import app.potoq.core.ml.runtime.OrtNativeException
import app.potoq.core.ml.util.Vectors
import app.potoq.core.model.AnalysisCoverage
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.model.OriginalCandidate
import app.potoq.core.model.SimilarDayGroup
import app.potoq.core.model.SimilarHit
import app.potoq.core.model.SimilarResult
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 비슷한 사진(R-01~R-04). 보이는 사진만 후보(휴지통 벡터는 남아 있어도 거른다).
 * 0.9.2: 분석 제외 폴더 사진도 후보에서 거르고(허용 비트셋, 순위 전에), 기준 사진이 제외 폴더면 분석 전과 같이 "쓸 수 없음".
 */
@Singleton
class RealSimilarRepository @Inject constructor(
    private val queries: IndexQueryDao,
    private val vectors: VectorIndex,
    private val core: SearchCore,
    private val embedder: ImageEmbedder,
    private val decoder: MediaDecoder,
) : SimilarRepository {
    private val config = SimilarConfig()
    private val ranker = SimilarRanker(config)

    override suspend fun similarTo(refs: List<MediaRef>): SimilarResult = withContext(Dispatchers.IO) {
        require(refs.size in 1..MAX_BASIS) { "1..$MAX_BASIS refs" }
        val cov = coverage()
        if (!allAnalyzedFolder(refs)) return@withContext unavailable(refs, cov)
        val basisVecs = refs.mapNotNull { vectors.vectors(it.id).firstOrNull() }
        if (basisVecs.size < refs.size) return@withContext unavailable(refs, cov)
        val basis = if (refs.size == 1) rows(listOf(refs[0].id)).firstOrNull()?.let(::basisOf) else null
        val split = search(Vectors.meanNormalized(basisVecs), refs.map { it.id }.toSet(), basis)
        result(refs, split, cov)
    }

    override suspend fun similarToExternal(uri: String): SimilarResult = withContext(Dispatchers.IO) {
        val cov = coverage()
        if (embedder.openImage() == null) return@withContext unavailable(emptyList(), cov)
        val img = when (val r = decoder.decodeExternal(uri, DecodeRequest(embed = true))) {
            is DecodeResult.Ok -> r.value
            is DecodeResult.Failed -> return@withContext unavailable(emptyList(), cov)
        }
        val v = img.use { d -> val bmp = d.embed ?: return@withContext unavailable(emptyList(), cov); try { embedder.embedImages(listOf(bmp), HtpPerfMode.BURST, Priority.QUERY)?.firstOrNull() } catch (e: OrtNativeException) { null } }
            ?: return@withContext unavailable(emptyList(), cov)
        val basis = SimilarBasis(null, img.sourceWidth, img.sourceHeight, 0, null)
        result(emptyList(), search(v, emptySet(), basis), cov)
    }

    override suspend fun previewRow(ref: MediaRef, limit: Int): List<MediaItem> = withContext(Dispatchers.IO) {
        if (!allAnalyzedFolder(listOf(ref))) return@withContext emptyList()
        val v = vectors.vectors(ref.id).firstOrNull() ?: return@withContext emptyList()
        val hits = vectors.search(v, visibleIds(), limit + 1, config.minCosine).filter { it.mediaId != ref.id }.take(limit)
        val items = core.items(hits.map { it.mediaId })
        hits.mapNotNull { items[it.mediaId] }
    }

    private suspend fun search(query: FloatArray, exclude: Set<Long>, basis: SimilarBasis?): app.potoq.core.index.rank.SimilarSplit {
        val t0 = System.nanoTime()
        return rank(query, exclude, basis).also { s ->
            PotoqLog.i(TAG) {
                "similar basis=${exclude.ifEmpty { setOf("external") }.joinToString(",")} originals=${s.originals.size} sameDay=${s.sameDay.size} " +
                    "otherDays=${s.otherDays.sumOf { it.second.size }}/${s.otherDays.size}d best=${(s.originals.map { it.first } + s.sameDay + s.otherDays.flatMap { it.second }).maxOfOrNull { it.cosine }?.let { "%.3f".format(it) } ?: "-"} " +
                    "${(System.nanoTime() - t0) / 1_000_000}ms"
            }
        }
    }

    private suspend fun rank(query: FloatArray, exclude: Set<Long>, basis: SimilarBasis?) =
        vectors.search(query, visibleIds(), config.topK + exclude.size, config.minCosine)
            .filter { it.mediaId !in exclude }
            .take(config.topK)
            .let { hits ->
                val byId = rows(hits.map { it.mediaId }).associateBy { it.mediaId }
                hits.mapNotNull { h ->
                    byId[h.mediaId]?.let { r -> SimilarCandidate(h.mediaId, h.cosine, r.dayKey, r.sortKey, r.width, r.height, r.sizeBytes, r.dhash) }
                }
            }
            .let { ranker.split(basis, it) }

    private suspend fun result(basis: List<MediaRef>, s: app.potoq.core.index.rank.SimilarSplit, cov: AnalysisCoverage): SimilarResult {
        val ids = s.originals.map { it.first.mediaId } + s.sameDay.map { it.mediaId } + s.otherDays.flatMap { d -> d.second.map { it.mediaId } }
        val items = core.items(ids)
        return SimilarResult(
            basis = basis,
            originals = s.originals.mapNotNull { (c, r) -> items[c.mediaId]?.let { OriginalCandidate(it, c.cosine, r.first, r.second) } },
            sameDay = s.sameDay.mapNotNull { c -> items[c.mediaId]?.let { SimilarHit(it, c.cosine) } },
            otherDays = s.otherDays.mapNotNull { (day, cs) ->
                cs.mapNotNull { c -> items[c.mediaId]?.let { SimilarHit(it, c.cosine) } }.takeIf { it.isNotEmpty() }?.let { SimilarDayGroup(day, it) }
            },
            coverage = cov,
            available = true,
        )
    }

    private fun basisOf(r: GroupingRow) = SimilarBasis(r.dayKey, r.width, r.height, r.sizeBytes, r.dhash)

    private suspend fun rows(ids: List<Long>): List<GroupingRow> = ids.chunked(900).flatMap { chunk ->
        queries.features(rawQuery(
            "SELECT m.id AS media_id, m.sort_key, m.day_key, COALESCE(m.width, 0) AS width, COALESCE(m.height, 0) AS height, " +
                "COALESCE(m.size_bytes, 0) AS size_bytes, f.dhash, f.sharpness FROM media m LEFT JOIN media_features f ON f.media_id = m.id " +
                "WHERE m.id IN (${chunk.joinToString(",")})",
            emptyList(),
        ))
    }

    /** 후보: 보이고 분석 제외 폴더가 아닌 사진. */
    private suspend fun visibleIds(): List<Long> =
        queries.keys(rawQuery("SELECT m.id AS media_id, m.day_key, m.sort_key FROM media m WHERE ${MediaFilterSql.ANALYSIS_VISIBLE}", emptyList())).map { it.mediaId }

    /** 기준 사진이 모두 분석 제외 폴더 밖인가(휴지통 여부는 보지 않는다: 예전과 같이 벡터로 판단). */
    private suspend fun allAnalyzedFolder(refs: List<MediaRef>): Boolean {
        val ids = refs.map { it.id }.distinct()
        val inExcluded = queries.count(rawQuery(
            "SELECT COUNT(*) FROM media m WHERE m.id IN (${ids.joinToString(",")}) AND NOT ${MediaFilterSql.ANALYZED_FOLDER}", emptyList(),
        ))
        return inExcluded == 0
    }

    private suspend fun coverage() = queries.coverageNow().let { AnalysisCoverage(it.analyzed, it.total) }

    private fun unavailable(basis: List<MediaRef>, cov: AnalysisCoverage) =
        SimilarResult(basis, emptyList(), emptyList(), emptyList(), cov, available = false)

    companion object {
        private const val TAG = "Search"
        const val MAX_BASIS = 10
    }
}
