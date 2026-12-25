package app.potoq.core.data.search

import app.potoq.core.common.log.PotoqLog
import app.potoq.core.common.time.Clock
import app.potoq.core.data.album.AutoAlbumWriter
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.index.IndexQueryDao
import app.potoq.core.database.index.SearchHistoryDao
import app.potoq.core.database.user.AlbumDao
import app.potoq.core.database.user.AlbumEntity
import app.potoq.core.database.user.AlbumTypes
import app.potoq.core.domain.SearchRepository
import app.potoq.core.index.rank.Ranked
import app.potoq.core.model.AnalysisCoverage
import app.potoq.core.model.MediaItem
import app.potoq.core.model.ParsedQuery
import app.potoq.core.model.SearchGroup
import app.potoq.core.model.SearchHistoryEntry
import app.potoq.core.model.SearchHit
import app.potoq.core.model.SearchPhase
import app.potoq.core.model.SearchQuery
import app.potoq.core.model.SearchResult
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * 찾기(S-01~S-11). 점진 방출: 글자·조건 결과 PARTIAL → 의미 결과를 합쳐 COMPLETE.
 * 그 뒤 분석 범위(벡터 수)·OCR 이 늘면 다시 계산해 COMPLETE 를 또 방출한다(Flow 는 끝나지 않는다).
 */
@Singleton
class RealSearchRepository @Inject constructor(
    private val db: PotoqDatabase,
    private val core: SearchCore,
    private val queries: IndexQueryDao,
    private val history: SearchHistoryDao,
    private val albums: AlbumDao,
    private val autoAlbums: AutoAlbumWriter,
    private val clock: Clock,
) : SearchRepository {

    private companion object {
        const val TAG = "Search"
    }

    override fun parse(text: String): ParsedQuery = core.parser.parse(text)

    override fun search(query: SearchQuery): Flow<SearchResult> {
        val blank = query.text.isBlank()
        if (query.isEmpty && query.relativePeriod == null) {
            return flow { emit(empty(query, queries.coverageNow().let { AnalysisCoverage(it.analyzed, it.total) })) }
        }
        // 조건이 읽는 테이블(SqlWhere.tables) + 결과 행 + 메모 + 색인. 사용자 변경은 바로, 색인은 많아야 3초마다 다시 계산한다.
        return db.indexAwareChanges(core.watchedTables(query))
            .conflate()
            .let { changes ->
                flow {
                    var last: SearchResult? = null
                    changes.collect {
                        for (r in compute(query, blank, emitPartial = last == null)) {
                            if (r != last) emit(r)
                            last = r
                        }
                    }
                }
            }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)
    }

    /** 한 번 계산: 첫 회에는 PARTIAL 과 COMPLETE 둘, 이후에는 COMPLETE 하나. */
    private suspend fun compute(q: SearchQuery, blank: Boolean, emitPartial: Boolean): List<SearchResult> {
        val t0 = System.nanoTime()
        val cov = queries.coverageNow().let { AnalysisCoverage(it.analyzed, it.total) }
        val allow = core.allowed(q).associateBy { it.mediaId }
        if (blank) {
            PotoqLog.d(TAG) { "conditions only: ${allow.size} in ${ms(t0, System.nanoTime())}ms" }
            val all = allow.values.map { app.potoq.core.index.rank.Candidate(it.mediaId, it.dayKey, it.sortKey) }
            return listOf(result(q, SearchPhase.COMPLETE, core.rank(q, all, conditionOnly = true), cov, semantic = true))
        }
        val t1 = System.nanoTime()
        val text = core.textCandidates(q.text, q, allow)
        val t2 = System.nanoTime()
        val out = ArrayList<SearchResult>(2)
        if (emitPartial) out += result(q, SearchPhase.PARTIAL, core.rank(q, text, false), cov, semantic = core.runtimeReady())
        val t3 = System.nanoTime()
        val sem = core.semanticCandidates(q.text, allow)
        val t4 = System.nanoTime()
        val ranked = core.rank(q, text + sem.orEmpty(), false)
        val t5 = System.nanoTime()
        out += result(q, SearchPhase.COMPLETE, ranked, cov, semantic = sem != null)
        PotoqLog.i(TAG) {
            val scores = (ranked.groups.flatMap { it.hits } + ranked.others).map { it.score }.sortedDescending()
            "\"${q.text.trim()}\" allow=${allow.size} ${ms(t0, t1)}ms text=${text.size} ${ms(t1, t2)}ms " +
                "semantic=${sem?.size ?: "off"} ${ms(t3, t4)}ms rank ${ms(t4, t5)}ms items ${ms(t5, System.nanoTime())}ms " +
                "shown=${ranked.groups.sumOf { it.hits.size }} folded=${ranked.others.size} " +
                "top=${scores.firstOrNull()?.let { "%.3f".format(it) } ?: "-"} 10th=${scores.getOrNull(9)?.let { "%.3f".format(it) } ?: "-"} " +
                "coverage=${cov.analyzed}/${cov.total}${if (emitPartial) " first" else ""}"
        }
        return out
    }

    private fun ms(a: Long, b: Long) = (b - a) / 1_000_000

    private suspend fun result(q: SearchQuery, phase: SearchPhase, r: Ranked, cov: AnalysisCoverage, semantic: Boolean): SearchResult {
        val ids = r.groups.flatMap { g -> g.hits.map { it.c.mediaId } } + r.others.map { it.c.mediaId }
        val items = core.items(ids)
        fun hit(h: app.potoq.core.index.rank.RankedHit): SearchHit? =
            items[h.c.mediaId]?.let { SearchHit(it, h.score, h.c.matched, h.c.snippet) }
        return SearchResult(
            query = q,
            phase = phase,
            groups = r.groups.mapNotNull { g -> g.hits.mapNotNull(::hit).takeIf { it.isNotEmpty() }?.let { SearchGroup(g.dayKey, it, g.best) } },
            others = r.others.mapNotNull(::hit),
            coverage = cov,
            semanticAvailable = semantic,
        )
    }

    private fun empty(q: SearchQuery, cov: AnalysisCoverage) =
        SearchResult(q, SearchPhase.COMPLETE, emptyList(), emptyList(), cov, semanticAvailable = core.runtimeReady())

    override fun history(): Flow<List<SearchHistoryEntry>> = history.recent().map { rows ->
        rows.mapNotNull { r ->
            val q = r.chipsJson?.let { runCatching { SearchQuery.decode(it) }.getOrNull() } ?: SearchQuery(r.text)
            SearchHistoryEntry(r.id, q, r.usedAt)
        }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    override suspend fun recordHistory(query: SearchQuery) = withContext(Dispatchers.IO) {
        if (query.isEmpty && query.relativePeriod == null) return@withContext
        history.record(query.text.trim(), query.encode(), clock.nowMs())
    }

    override suspend fun deleteHistory(id: Long?) = withContext(Dispatchers.IO) {
        if (id == null) history.deleteAll() else history.delete(id)
    }

    override suspend fun saveAsAlbum(query: SearchQuery, name: String): Long = withContext(Dispatchers.IO) {
        require(name.isNotBlank()) { "blank album name" }
        val now = clock.nowMs()
        val id = albums.insert(AlbumEntity(type = AlbumTypes.SMART, name = name.trim(), queryJson = query.encode(), createdAt = now, updatedAt = now))
        autoAlbums.materialize(id, core.matchingIds(query))
        id
    }
}

/** 자동 앨범에 넣을 사진: 첫 화면 결과(접힌 "그 밖의 결과" 제외). 상대 기간은 지금 시각으로 푼다. */
suspend fun SearchCore.matchingIds(q: SearchQuery): List<Long> {
    val allow = allowed(q).associateBy { it.mediaId }
    if (q.text.isBlank()) return allow.keys.toList()
    val cands = textCandidates(q.text, q, allow) + semanticCandidates(q.text, allow).orEmpty()
    return rank(q, cands, conditionOnly = false).groups.flatMap { g -> g.hits.map { it.c.mediaId } }
}


