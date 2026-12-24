package app.potoq.core.data.search

import app.potoq.core.common.time.Clock
import app.potoq.core.data.library.toItem
import app.potoq.core.database.index.IndexDao
import app.potoq.core.database.index.IndexQueryDao
import app.potoq.core.database.index.KeyRow
import app.potoq.core.database.media.MediaDao
import app.potoq.core.database.media.MediaFilterSql
import app.potoq.core.database.media.rawQuery
import app.potoq.core.index.query.QueryParser
import app.potoq.core.index.rank.Candidate
import app.potoq.core.index.rank.Ranked
import app.potoq.core.index.rank.RankingConfig
import app.potoq.core.index.rank.SearchRanker
import app.potoq.core.index.text.TextMatcher
import app.potoq.core.index.text.TextNormalizer
import app.potoq.core.index.vector.VectorIndex
import app.potoq.core.ml.runtime.HtpPerfMode
import app.potoq.core.ml.runtime.ModelRuntime
import app.potoq.core.model.MatchKind
import app.potoq.core.model.MediaItem
import app.potoq.core.model.SearchQuery
import app.potoq.core.model.SearchSort
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 검색 계산(ARCHITECTURE 2.5 검색 흐름). [RealSearchRepository] 와 자동 앨범 갱신([SmartAlbumRefresher])이 같이 쓴다.
 * 모든 조회는 보이는 사진(MediaFilterSql.VISIBLE)만 본다 — 휴지통 사진 벡터는 지우지 않고 여기서 거른다.
 */
@Singleton
class SearchCore @Inject constructor(
    private val mediaDao: MediaDao,
    private val indexDao: IndexDao,
    private val queries: IndexQueryDao,
    private val vectors: VectorIndex,
    private val runtime: ModelRuntime,
    private val clock: Clock,
) {
    val config = RankingConfig.DEFAULT
    private val ranker = SearchRanker(config)
    val parser = QueryParser({ ZoneId.systemDefault() }) { Instant.ofEpochMilli(clock.nowMs()).atZone(ZoneId.systemDefault()).toLocalDate() }

    /** 상대 기간을 지금 시각으로 풀어 filter.period 에 넣는다(DOMAIN_API 7.4). */
    fun effectiveFilter(q: SearchQuery) = q.relativePeriod?.let { p -> q.filter.copy(period = parser.rangeOf(p) ?: q.filter.period) } ?: q.filter

    /** 조건(기간·종류·출처 …)을 통과한 보이는 사진. */
    suspend fun allowed(q: SearchQuery): List<KeyRow> {
        val w = MediaFilterSql.where(effectiveFilter(q), null)
        return queries.keys(rawQuery("SELECT m.id AS media_id, m.day_key, m.sort_key FROM media m WHERE ${w.clause}", w.args))
    }

    /** 글자 근거: OCR(FTS 2글자 조각, 1글자는 LIKE), 메모, 파일명. [allow] 안의 사진만. */
    suspend fun textCandidates(text: String, allow: Map<Long, KeyRow>): List<Candidate> {
        val norm = TextNormalizer.normalize(text)
        if (norm.isEmpty() || allow.isEmpty()) return emptyList()
        val out = ArrayList<Candidate>()
        // OCR
        val ocrIds = if (norm.length == 1) {
            indexDao.ocrLike(norm, TEXT_LIMIT).map { it.mediaId }
        } else {
            indexDao.ftsMatch(TextNormalizer.matchExpression(TextNormalizer.bigrams(norm), any = true), TEXT_LIMIT)
        }.filter { it in allow }
        for (chunk in ocrIds.chunked(500)) {
            for (row in chunk.mapNotNull { indexDao.ocr(it) }) {
                val m = TextMatcher.match(norm, row.norm) ?: continue
                val boost = ranker.textBoost(m.contiguous, m.gramRatio, memo = false)
                if (boost <= 0f) continue
                val k = allow.getValue(row.mediaId)
                out += Candidate(row.mediaId, k.dayKey, k.sortKey, textScore = boost, matched = setOf(MatchKind.OCR_TEXT),
                    snippet = TextMatcher.snippet(row.raw, norm))
            }
        }
        // 메모(행이 적어 전부 읽고 정규화해 비교)
        val memos = queries.texts(rawQuery(
            "SELECT f.media_id, f.memo AS norm FROM media_flag f JOIN media m ON m.id = f.media_id " +
                "WHERE f.memo IS NOT NULL AND ${MediaFilterSql.VISIBLE} LIMIT $TEXT_LIMIT", emptyList(),
        ))
        for (r in memos) {
            if (r.mediaId !in allow) continue
            val m = TextMatcher.match(norm, TextNormalizer.normalize(r.norm)) ?: continue
            val boost = ranker.textBoost(m.contiguous, m.gramRatio, memo = true)
            if (boost <= 0f) continue
            val k = allow.getValue(r.mediaId)
            out += Candidate(r.mediaId, k.dayKey, k.sortKey, textScore = boost, matched = setOf(MatchKind.MEMO),
                snippet = TextMatcher.snippet(r.norm, norm))
        }
        // 파일명(연속 일치만)
        val names = queries.texts(rawQuery(
            "SELECT m.id AS media_id, m.display_name AS norm FROM media m WHERE m.display_name LIKE ? AND ${MediaFilterSql.VISIBLE} LIMIT $TEXT_LIMIT",
            listOf("%${text.trim()}%"),
        ))
        for (r in names) {
            val k = allow[r.mediaId] ?: continue
            out += Candidate(r.mediaId, k.dayKey, k.sortKey, textScore = config.contiguousBoost, matched = setOf(MatchKind.FILENAME))
        }
        return out
    }

    /** 의미 근거. 모델이 없으면 null(semanticAvailable = false). */
    suspend fun semanticCandidates(text: String, allow: Map<Long, KeyRow>): List<Candidate>? {
        val enc = runtime.text() ?: return null
        if (text.isBlank() || allow.isEmpty()) return emptyList()
        val cfg = runtime.runConfig(HtpPerfMode.BURST)
        val q = runtime.run { enc.embed(text.trim(), cfg) }
        val minCos = config.cosineAt(MIN_PROBABILITY)
        return vectors.search(q, allow.keys, SEMANTIC_TOP, minCos).map { h ->
            val k = allow.getValue(h.mediaId)
            Candidate(h.mediaId, k.dayKey, k.sortKey, cosine = h.cosine, matched = setOf(MatchKind.SEMANTIC))
        }
    }

    /** 모델 묶음이 설치돼 있어 의미 검색을 쓸 수 있는가(세션은 아직 안 열렸을 수 있다). */
    fun runtimeReady(): Boolean = runtime.bundleId != null

    fun rank(q: SearchQuery, candidates: List<Candidate>, conditionOnly: Boolean): Ranked {
        val merged = candidates.groupBy { it.mediaId }.values.map { it.reduce(ranker::merge) }
        return ranker.rank(merged, byDate = q.sort == SearchSort.DATE, conditionOnly = conditionOnly)
    }

    suspend fun items(ids: Collection<Long>): Map<Long, MediaItem> = ids.chunked(900).flatMap { chunk ->
        mediaDao.rows(rawQuery("SELECT ${MediaFilterSql.ROW_COLUMNS} FROM media m WHERE m.id IN (${chunk.joinToString(",")})", emptyList()))
    }.associate { it.id to it.toItem() }

    companion object {
        const val TEXT_LIMIT = 2000
        const val SEMANTIC_TOP = 500

        /** 이보다 낮은 확률은 "그 밖의 결과"에도 넣지 않는다(무관한 사진까지 늘어놓지 않게). */
        const val MIN_PROBABILITY = 0.005f
    }
}
