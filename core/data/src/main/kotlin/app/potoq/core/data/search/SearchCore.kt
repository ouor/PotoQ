package app.potoq.core.data.search

import app.potoq.core.common.log.PotoqLog
import app.potoq.core.common.time.Clock
import app.potoq.core.data.library.toItem
import app.potoq.core.database.index.IndexDao
import app.potoq.core.database.index.IndexQueryDao
import app.potoq.core.database.index.KeyRow
import app.potoq.core.database.media.MediaDao
import app.potoq.core.data.library.AlbumScopes
import app.potoq.core.database.media.MediaFilterSql
import app.potoq.core.database.media.SqlWhere
import app.potoq.core.database.media.rawQuery
import app.potoq.core.index.query.QueryParser
import app.potoq.core.index.rank.Candidate
import app.potoq.core.index.rank.Ranked
import app.potoq.core.index.rank.RankingConfig
import app.potoq.core.index.rank.SearchRanker
import app.potoq.core.index.text.TextMatcher
import app.potoq.core.index.text.TextNormalizer
import app.potoq.core.index.vector.VectorIndex
import app.potoq.core.ml.api.ModelStatus
import app.potoq.core.ml.api.TextEmbedder
import app.potoq.core.ml.runtime.OrtNativeException
import app.potoq.core.model.MatchKind
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaSurface
import app.potoq.core.model.SearchQuery
import app.potoq.core.model.SearchSort
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 검색 계산(ARCHITECTURE 2.5 검색 흐름). [RealSearchRepository] 와 자동 앨범 갱신([SmartAlbumRefresher])이 같이 쓴다.
 * 모든 조회는 보이는 사진(MediaFilterSql.VISIBLE)만 본다 — 휴지통 사진 벡터는 지우지 않고 여기서 거른다.
 * 0.9.2: 분석 제외 폴더 사진도 같은 방식으로 거른다(조건의 [MediaSurface.SEARCH], MediaFilterSql.ANALYZED_FOLDER). 허용 집합을 SQL 에서 줄여
 * 의미 검색은 순위를 매기기 전에(벡터 비트셋) 빠지므로 상위 K 는 보이는 사진으로 찬다.
 * 검색 저장 앨범 물질화만 [hideExcluded] = false([MediaSurface.LIBRARY])로 계산하고, 앨범을 읽을 때 숨긴다(다시 켜면 바로 보이게).
 * 조건에 앨범([app.potoq.core.model.MediaFilter.album], 앨범 안 검색)이 있으면 목록과 같은 범위([AlbumScopes])로 좁힌다.
 */
@Singleton
class SearchCore @Inject constructor(
    private val mediaDao: MediaDao,
    private val indexDao: IndexDao,
    private val queries: IndexQueryDao,
    private val vectors: VectorIndex,
    private val embedder: TextEmbedder,
    private val model: ModelStatus,
    private val clock: Clock,
    private val scopes: AlbumScopes,
) {
    val config = RankingConfig.DEFAULT
    private val ranker = SearchRanker(config)
    val parser = QueryParser({ ZoneId.systemDefault() }) { Instant.ofEpochMilli(clock.nowMs()).atZone(ZoneId.systemDefault()).toLocalDate() }

    /** 상대 기간을 지금 시각으로 풀어 filter.period 에 넣는다(DOMAIN_API 7.4). */
    fun effectiveFilter(q: SearchQuery) = q.relativePeriod?.let { p -> q.filter.copy(period = parser.rangeOf(p) ?: q.filter.period) } ?: q.filter

    /** 조건(기간·종류·출처 …)을 통과한 보이는 사진. [hideExcluded] = 분석 제외 폴더 사진을 뺀다(찾기 화면은 언제나). */
    suspend fun allowed(q: SearchQuery, hideExcluded: Boolean = true): List<KeyRow> {
        val w = where(q, hideExcluded)
        return queries.keys(rawQuery("SELECT m.id AS media_id, m.day_key, m.sort_key FROM media m WHERE ${w.clause}", w.args))
    }

    private suspend fun where(q: SearchQuery, hideExcluded: Boolean = true): SqlWhere {
        val f = effectiveFilter(q).copy(surface = if (hideExcluded) MediaSurface.SEARCH else MediaSurface.LIBRARY)
        return MediaFilterSql.where(f, scopes.of(f.album))
    }

    /** 이 질의의 결과가 읽는 테이블: 조건([SqlWhere.tables], 분석할 폴더·앨범 범위 포함) + 결과 행 + 메모 + 색인. */
    suspend fun watchedTables(q: SearchQuery): Set<String> =
        where(q).tables + MediaFilterSql.ROW_TABLES + "media_flag" + setOf("vector_slot", "ocr_text", "search_fts") +
            (if (q.filter.album != null) setOf("album", "album_item") else emptySet())

    /**
     * 글자 근거: OCR, 메모, 파일명(리뷰 M3·M4, ARCHITECTURE 2.5·12.2-7).
     * - 조건 필터는 SQL 안(LIMIT 앞), 최근순. [allow] 는 날짜 열쇠를 얻는 데만 쓴다.
     * - OCR: 2글자 조각을 모두(AND) 가진 사진 먼저. 그것이 [WIDEN_BELOW] 장보다 적으면 조각 하나라도(OR) 가진 사진으로 넓힌다
     *   (부분 일치 가산은 [TextMatcher] 가 다시 거른다). 1글자는 LIKE.
     * - 파일명: 숫자만인 질의·[FILENAME_MIN_CHARS] 글자 미만은 보지 않는다. 기본 카메라·캡처 이름의 숫자(날짜·시각)를 뺀 나머지에서만 찾는다.
     */
    suspend fun textCandidates(text: String, q: SearchQuery, allow: Map<Long, KeyRow>, hideExcluded: Boolean = true): List<Candidate> {
        val norm = TextNormalizer.normalize(text)
        if (norm.isEmpty() || allow.isEmpty()) return emptyList()
        val w = where(q, hideExcluded)
        val out = ArrayList<Candidate>()
        for (row in ocrRows(norm, w)) {
            val k = allow[row.mediaId] ?: continue
            val m = TextMatcher.match(norm, row.norm) ?: continue
            val boost = ranker.textBoost(m.contiguous, m.gramRatio, memo = false)
            if (boost <= 0f) continue
            out += Candidate(row.mediaId, k.dayKey, k.sortKey, textScore = boost, matched = setOf(MatchKind.OCR_TEXT),
                snippet = TextMatcher.snippet(row.raw, norm))
        }
        // 메모(행이 적어 전부 읽고 정규화해 비교)
        val memos = queries.texts(rawQuery(
            "SELECT fl.media_id, fl.memo AS norm FROM media_flag fl JOIN media m ON m.id = fl.media_id " +
                "WHERE fl.memo IS NOT NULL AND ${w.clause} ORDER BY m.sort_key DESC LIMIT $TEXT_LIMIT", w.args,
        ))
        for (r in memos) {
            val k = allow[r.mediaId] ?: continue
            val m = TextMatcher.match(norm, TextNormalizer.normalize(r.norm)) ?: continue
            val boost = ranker.textBoost(m.contiguous, m.gramRatio, memo = true)
            if (boost <= 0f) continue
            out += Candidate(r.mediaId, k.dayKey, k.sortKey, textScore = boost, matched = setOf(MatchKind.MEMO),
                snippet = TextMatcher.snippet(r.norm, norm))
        }
        if (filenameSearchable(norm)) {
            val names = queries.texts(rawQuery(
                "SELECT m.id AS media_id, m.display_name AS norm FROM media m WHERE m.display_name LIKE ? ESCAPE '\\' AND ${w.clause} " +
                    "ORDER BY m.sort_key DESC LIMIT $TEXT_LIMIT",
                listOf("%${likeEscape(text.trim())}%") + w.args,
            ))
            for (r in names) {
                val k = allow[r.mediaId] ?: continue
                if (!TextNormalizer.normalize(filenameWords(r.norm)).contains(norm)) continue
                out += Candidate(r.mediaId, k.dayKey, k.sortKey, textScore = config.filenameBoost, matched = setOf(MatchKind.FILENAME))
            }
        }
        return out
    }

    private suspend fun ocrRows(norm: String, w: app.potoq.core.database.media.SqlWhere): List<app.potoq.core.database.index.OcrHit> {
        if (norm.codePointCount(0, norm.length) == 1) {
            return queries.ocrHits(rawQuery(
                "SELECT o.media_id, o.norm, o.raw FROM ocr_text o JOIN media m ON m.id = o.media_id " +
                    "WHERE o.norm LIKE ? ESCAPE '\\' AND ${w.clause} ORDER BY m.sort_key DESC LIMIT $TEXT_LIMIT",
                listOf("%${likeEscape(norm)}%") + w.args,
            ))
        }
        val grams = TextNormalizer.bigrams(norm)
        fun fts(any: Boolean, exclude: Collection<Long>) = rawQuery(
            "SELECT o.media_id, o.norm, o.raw FROM search_fts f JOIN ocr_text o ON o.media_id = f.media_id JOIN media m ON m.id = f.media_id " +
                "WHERE f.grams MATCH ? AND f.kind = ${IndexDao.FTS_KIND_OCR} AND ${w.clause}" +
                (if (exclude.isEmpty()) "" else " AND m.id NOT IN (${exclude.joinToString(",")})") +
                " ORDER BY m.sort_key DESC LIMIT $TEXT_LIMIT",
            listOf<Any>(TextNormalizer.matchExpression(grams, any = any)) + w.args,
        )
        val all = queries.ocrHits(fts(any = false, emptyList()))
        if (all.size >= WIDEN_BELOW || grams.size < 2) return all
        return all + queries.ocrHits(fts(any = true, all.map { it.mediaId }))
    }

    /** 의미 근거. 모델이 없으면 null(semanticAvailable = false). */
    suspend fun semanticCandidates(text: String, allow: Map<Long, KeyRow>): List<Candidate>? {
        if (embedder.openText() == null) return null
        if (text.isBlank() || allow.isEmpty()) return emptyList()
        // 실행 중 ORT 오류: 런타임이 세션을 다시 만든다. 이 질의는 글자 근거만으로(의미 검색 없음 표시).
        val t0 = System.nanoTime()
        // 질의 문장 틀(S2-04): 한글 질의는 "a photo of {q}". 틀이 여럿이면 벡터 평균.
        val q = try {
            val vs = config.prompts(text).map { embedder.embedText(it) ?: return null }
            if (vs.size == 1) vs[0] else app.potoq.core.ml.util.Vectors.meanNormalized(vs)
        } catch (e: OrtNativeException) {
            PotoqLog.w(TAG, e) { "text encoder failed (${e.code}), text-only results" }
            null
        } ?: return null
        val t1 = System.nanoTime()
        val minCos = config.cosineAt(MIN_PROBABILITY)
        val hits = vectors.search(q, allow.keys, SEMANTIC_TOP, minCos)
        PotoqLog.d(TAG) {
            "semantic encode ${(t1 - t0) / 1_000_000}ms vectors ${(System.nanoTime() - t1) / 1_000_000}ms over ${allow.size} → ${hits.size}" +
                " maxCos=${hits.maxOfOrNull { it.cosine }?.let { "%.4f".format(it) } ?: "-"}"
        }
        return hits.map { h ->
            val k = allow.getValue(h.mediaId)
            Candidate(h.mediaId, k.dayKey, k.sortKey, cosine = h.cosine, matched = setOf(MatchKind.SEMANTIC))
        }
    }

    /** 모델 묶음이 설치돼 있어 의미 검색을 쓸 수 있는가(세션은 아직 안 열렸을 수 있다). */
    fun runtimeReady(): Boolean = model.bundleKey != null

    /**
     * 찾기 마지막 결과(COMPLETE)와 저장한 검색 앨범이 함께 쓰는 계산(CYCLE2 S2-01: 장수 규칙 하나).
     * 글자 근거 [text] 를 이미 구했으면 넘긴다(점진 방출이 다시 읽지 않게).
     */
    suspend fun complete(q: SearchQuery, allow: Map<Long, KeyRow>, text: List<Candidate>? = null, hideExcluded: Boolean = true): Complete {
        if (q.text.isBlank()) {
            val all = allow.values.map { Candidate(it.mediaId, it.dayKey, it.sortKey) }
            return Complete(rank(q, all, conditionOnly = true), semantic = emptyList())
        }
        val t = text ?: textCandidates(q.text, q, allow, hideExcluded)
        val sem = semanticCandidates(q.text, allow)
        return Complete(rank(q, t + sem.orEmpty(), conditionOnly = false), sem)
    }

    /** @property semantic 의미 후보. null 이면 의미 검색을 못 썼다(semanticAvailable = false). */
    class Complete(val ranked: Ranked, val semantic: List<Candidate>?) {
        /** 첫 화면 사진 = 결과 장수 = 저장한 검색 앨범 구성원. */
        val shownIds: List<Long> get() = ranked.groups.flatMap { g -> g.hits.map { it.c.mediaId } }
    }

    fun rank(q: SearchQuery, candidates: List<Candidate>, conditionOnly: Boolean): Ranked {
        val merged = candidates.groupBy { it.mediaId }.values.map { it.reduce(ranker::merge) }
        return ranker.rank(merged, byDate = q.sort == SearchSort.DATE, conditionOnly = conditionOnly)
    }

    suspend fun items(ids: Collection<Long>): Map<Long, MediaItem> = ids.chunked(900).flatMap { chunk ->
        mediaDao.rows(rawQuery("SELECT ${MediaFilterSql.ROW_COLUMNS} FROM media m WHERE m.id IN (${chunk.joinToString(",")})", emptyList()))
    }.associate { it.id to it.toItem() }

    companion object {
        private const val TAG = "Search"
        const val TEXT_LIMIT = 2000

        /** OCR 조각 AND 결과가 이보다 적으면 OR 로 넓힌다. */
        const val WIDEN_BELOW = 20

        const val FILENAME_MIN_CHARS = 3

        /** 숫자만이거나 너무 짧으면 파일명은 보지 않는다(날짜·번호가 우연히 겹친다). */
        fun filenameSearchable(norm: String): Boolean {
            val cps = norm.codePoints().filter { !Character.isWhitespace(it) }.toArray()
            return cps.size >= FILENAME_MIN_CHARS && !cps.all { Character.isDigit(it) || it == '-'.code || it == '_'.code || it == '.'.code }
        }

        private val DEFAULT_NAME = Regex("""^(img|vid|pxl|dsc|dscn|dcim|mvimg|screenshot|screen_recording|screenrecord|kakaotalk|photo|video|image)(?=[_\-\s]|\d)""", RegexOption.IGNORE_CASE)
        private val DIGITS = Regex("""\d+""")

        /** 파일명에서 찾을 부분: 확장자·기본 접두어·숫자 덩어리(날짜·시각·번호)를 뺀 나머지. 예: `Screenshot_20240101-1234_KakaoTalk.jpg` → `kakaotalk`. */
        fun filenameWords(name: String): String {
            val base = name.substringBeforeLast('.', name)
            return DIGITS.replace(DEFAULT_NAME.replace(base, ""), " ").replace('_', ' ').replace('-', ' ').trim()
        }

        /** LIKE 의 %·_·\ 를 글자 그대로. */
        fun likeEscape(s: String): String = s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        const val SEMANTIC_TOP = 500

        /** 이보다 낮은 확률은 "그 밖의 결과"에도 넣지 않는다(무관한 사진까지 늘어놓지 않게). */
        const val MIN_PROBABILITY = 0.005f
    }
}
