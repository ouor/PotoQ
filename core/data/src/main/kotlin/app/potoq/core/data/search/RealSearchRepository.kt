package app.potoq.core.data.search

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
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.sample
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

    override fun parse(text: String): ParsedQuery = core.parser.parse(text)

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    override fun search(query: SearchQuery): Flow<SearchResult> {
        val blank = query.text.isBlank()
        if (query.isEmpty && query.relativePeriod == null) {
            return flow { emit(empty(query, queries.coverageNow().let { AnalysisCoverage(it.analyzed, it.total) })) }
        }
        // 사용자 변경(사진·표시)은 바로, 분석이 채우는 색인(벡터·OCR)은 많아야 INDEX_REFRESH_MS 마다 한 번 다시 계산한다.
        val user = db.invalidationTracker.createFlow("media", "media_flag", emitInitialState = true)
        val index = db.invalidationTracker.createFlow("vector_slot", "ocr_text", emitInitialState = false).sample(INDEX_REFRESH_MS)
        return merge(user, index)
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
        val cov = queries.coverageNow().let { AnalysisCoverage(it.analyzed, it.total) }
        val allow = core.allowed(q).associateBy { it.mediaId }
        if (blank) {
            val all = allow.values.map { app.potoq.core.index.rank.Candidate(it.mediaId, it.dayKey, it.sortKey) }
            return listOf(result(q, SearchPhase.COMPLETE, core.rank(q, all, conditionOnly = true), cov, semantic = true))
        }
        val text = core.textCandidates(q.text, q, allow)
        val out = ArrayList<SearchResult>(2)
        if (emitPartial) out += result(q, SearchPhase.PARTIAL, core.rank(q, text, false), cov, semantic = core.runtimeReady())
        val sem = core.semanticCandidates(q.text, allow)
        out += result(q, SearchPhase.COMPLETE, core.rank(q, text + sem.orEmpty(), false), cov, semantic = sem != null)
        return out
    }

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



/** 분석 중 검색 결과 다시 계산 간격(ms). */
private const val INDEX_REFRESH_MS = 3_000L
