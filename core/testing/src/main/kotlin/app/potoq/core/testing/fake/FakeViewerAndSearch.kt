package app.potoq.core.testing.fake

import androidx.paging.PagingData
import app.potoq.core.domain.SearchRepository
import app.potoq.core.domain.SimilarRepository
import app.potoq.core.domain.ViewerRepository
import app.potoq.core.model.ActionResult
import app.potoq.core.model.MotionVideo
import app.potoq.core.model.AlbumType
import app.potoq.core.model.AnalysisCoverage
import app.potoq.core.model.DateRange
import app.potoq.core.model.FailReason
import app.potoq.core.model.MediaFilter
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.model.OcrBlocks
import app.potoq.core.model.OcrLine
import app.potoq.core.model.OriginalCandidate
import app.potoq.core.model.ParsedQuery
import app.potoq.core.model.PeriodPreset
import app.potoq.core.model.RecognizedPeriod
import app.potoq.core.model.SearchGroup
import app.potoq.core.model.SearchHistoryEntry
import app.potoq.core.model.SearchHit
import app.potoq.core.model.SearchPhase
import app.potoq.core.model.SearchQuery
import app.potoq.core.model.SearchResult
import app.potoq.core.model.SearchSort
import app.potoq.core.model.SentRecord
import app.potoq.core.model.SimilarDayGroup
import app.potoq.core.model.SimilarHit
import app.potoq.core.model.SimilarResult
import app.potoq.core.model.ViewerContext
import app.potoq.core.testing.paging.asPagingFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FakeViewerRepository @Inject constructor(
    private val world: FakeWorld,
    private val search: FakeSearchRepository,
) : ViewerRepository {

    private fun list(s: FakeWorld.State, context: ViewerContext): List<MediaItem> = when (context) {
        is ViewerContext.Timeline -> world.filtered(s, context.filter).map { world.item(s, it) }
        is ViewerContext.Search -> search.compute(s, context.query, semanticDone = true).let { r ->
            r.groups.flatMap { g -> g.hits.map { it.item } } + r.others.map { it.item }
        }
        is ViewerContext.Refs -> context.refs.mapNotNull { r -> s.byId[r.id]?.takeIf { it.id !in s.trashed }?.let { world.item(s, it) } }
        is ViewerContext.Trash -> s.trashed.entries.sortedByDescending { it.value }.mapNotNull { s.byId[it.key] }.map { world.item(s, it) }
        is ViewerContext.Foreign -> emptyList()
    }

    override fun pagerSource(context: ViewerContext): Flow<PagingData<MediaItem>> =
        world.both.map { (s, _) -> list(s, context) }.distinctUntilChanged().flatMapLatest { it.asPagingFlow() }

    override fun item(context: ViewerContext, ref: MediaRef): Flow<MediaItem?> = world.both.map { (s, _) ->
        val m = s.byId[ref.id]
        when {
            m == null -> null
            context is ViewerContext.Trash -> m.takeIf { it.id in s.trashed }?.let { world.item(s, it) }
            else -> m.takeIf { it.id !in s.trashed && world.accessible(s, it) }?.let { world.item(s, it) }
        }
    }.distinctUntilChanged()

    override suspend fun startIndex(context: ViewerContext): Int {
        val start = context.start ?: return 0
        return list(world.current, context).indexOfFirst { it.ref == start }.coerceAtLeast(0)
    }

    override suspend fun resolveExternal(uri: String, mime: String?): ViewerContext {
        world.latency()
        val id = uri.substringAfterLast('/').toLongOrNull()
        val m = id?.let { world.current.byId[it] } ?: return ViewerContext.Foreign(uri, mime)
        return ViewerContext.Timeline(MediaFilter(album = app.potoq.core.model.AlbumId.Folder(m.bucketId), includeArchived = true), m.item.ref)
    }

    /** 가짜 사진에는 실제 파일이 없어 재생할 구간이 없다(뷰어는 사진만 보여 준다). */
    override suspend fun motionVideo(ref: MediaRef): MotionVideo? = null

    override suspend fun textBlocks(ref: MediaRef): OcrBlocks? {
        val s = world.current
        val m = s.byId[ref.id] ?: return null
        if (m.ocr == null || m.id !in world.analyzedIds(s)) return null
        val lines = m.ocr.lines()
        return OcrBlocks(ref, lines.mapIndexed { i, text ->
            val top = 0.2f + i * 0.08f
            OcrLine(text, floatArrayOf(0.1f, top, 0.9f, top, 0.9f, top + 0.05f, 0.1f, top + 0.05f))
        })
    }

    override fun memo(ref: MediaRef): Flow<String?> = world.both.map { (s, _) -> s.memos[ref.id] }.distinctUntilChanged()

    override suspend fun setMemo(ref: MediaRef, text: String?): ActionResult {
        world.latency()
        if (world.scenarios.current.failWrites) return ActionResult.Failed(FailReason.IO_ERROR)
        if (text != null && text.length > 200) return ActionResult.Failed(FailReason.INVALID_INPUT)
        world.update { s -> s.copy(memos = if (text.isNullOrBlank()) s.memos - ref.id else s.memos + (ref.id to text)) }
        return ActionResult.Done
    }

    override fun sentRecords(ref: MediaRef): Flow<List<SentRecord>> =
        world.both.map { (s, _) -> s.sent.filter { it.ref.id == ref.id }.sortedByDescending { it.sentAt } }.distinctUntilChanged()

    override suspend fun deleteSentRecord(id: Long) = world.update { s -> s.copy(sent = s.sent.filterNot { it.id == id }) }
}

@Singleton
class FakeSearchRepository @Inject constructor(private val world: FakeWorld) : SearchRepository {

    override fun parse(text: String): ParsedQuery {
        val today = LocalDate.now(java.time.Clock.fixed(Instant.ofEpochMilli(world.nowMs()), world.zone))
        fun range(from: LocalDate, toExclusive: LocalDate) =
            DateRange(from.atStartOfDay(world.zone).toInstant().toEpochMilli(), toExclusive.atStartOfDay(world.zone).toInstant().toEpochMilli())
        val monthStart = today.withDayOfMonth(1)
        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val table = listOf(
            "오늘" to (PeriodPreset.TODAY to range(today, today.plusDays(1))),
            "어제" to (PeriodPreset.YESTERDAY to range(today.minusDays(1), today)),
            "이번 주" to (PeriodPreset.THIS_WEEK to range(weekStart, weekStart.plusWeeks(1))),
            "지난주" to (PeriodPreset.LAST_WEEK to range(weekStart.minusWeeks(1), weekStart)),
            "이번 달" to (PeriodPreset.THIS_MONTH to range(monthStart, monthStart.plusMonths(1))),
            "지난달" to (PeriodPreset.LAST_MONTH to range(monthStart.minusMonths(1), monthStart)),
            "올해" to (PeriodPreset.THIS_YEAR to range(today.withDayOfYear(1), today.withDayOfYear(1).plusYears(1))),
            "재작년" to (PeriodPreset.YEAR_BEFORE_LAST to range(today.withDayOfYear(1).minusYears(2), today.withDayOfYear(1).minusYears(1))),
            "작년" to (PeriodPreset.LAST_YEAR to range(today.withDayOfYear(1).minusYears(1), today.withDayOfYear(1))),
        )
        for ((word, value) in table) {
            val at = text.indexOf(word)
            if (at >= 0) {
                val remaining = (text.substring(0, at) + text.substring(at + word.length)).trim().replace(Regex("\\s+"), " ")
                return ParsedQuery(text, remaining, RecognizedPeriod(value.first, value.second, at, at + word.length))
            }
        }
        Regex("(\\d{1,2})월").find(text)?.let { match ->
            val month = match.groupValues[1].toInt()
            if (month in 1..12) {
                var start = today.withMonth(month).withDayOfMonth(1)
                if (start.isAfter(today)) start = start.minusYears(1)
                val remaining = text.removeRange(match.range).trim().replace(Regex("\\s+"), " ")
                return ParsedQuery(text, remaining, RecognizedPeriod(PeriodPreset.MONTH, range(start, start.plusMonths(1)), match.range.first, match.range.last + 1))
            }
        }
        return ParsedQuery(text, text.trim(), null)
    }

    /** 검색 계산(동기). 뷰어도 같은 순서를 쓰려고 공개한다. */
    internal fun compute(s: FakeWorld.State, query: SearchQuery, semanticDone: Boolean): SearchResult {
        val semanticAvailable = world.modelReady()
        val analyzed = world.analyzedIds(s)
        val candidates = world.filtered(s, query.filter)
        val total = s.visible.count { world.accessible(s, it) }
        val coverage = AnalysisCoverage(analyzed.size, total)
        if (query.isEmpty) return SearchResult(query, SearchPhase.COMPLETE, emptyList(), emptyList(), coverage, semanticAvailable)

        val hits = if (query.text.isBlank()) {
            candidates.map { SearchHit(world.item(s, it), 1f, emptySet()) }
        } else {
            candidates.mapNotNull { m ->
                val isAnalyzed = m.id in analyzed
                val sc = FakeSearch.score(m, query.text, semantic = semanticAvailable && semanticDone && isAnalyzed, ocrDone = isAnalyzed, memo = s.memos[m.id])
                if (sc.score < 0.05f) null else SearchHit(world.item(s, m), sc.score, sc.matched, sc.snippet)
            }
        }
        val fold = 0.3f
        val (main, others) = if (query.text.isBlank() || query.sort == SearchSort.DATE) hits to emptyList() else hits.partition { it.score >= fold }
        val groups = main.groupBy { it.item.dayKey }.map { (day, list) ->
            SearchGroup(day, list.sortedByDescending { it.score }, list.maxOf { it.score })
        }.let { g -> if (query.sort == SearchSort.RELEVANCE && query.text.isNotBlank()) g.sortedByDescending { it.bestScore } else g.sortedByDescending { it.dayKey } }
        val phase = if (semanticDone || !semanticAvailable) SearchPhase.COMPLETE else SearchPhase.PARTIAL
        return SearchResult(query, phase, groups, others.sortedByDescending { it.score }.take(300), coverage, semanticAvailable)
    }

    override fun search(query: SearchQuery): Flow<SearchResult> = world.both.flatMapLatest { (s, _) ->
        flow {
            world.latency()
            val semantic = world.modelReady() && query.text.isNotBlank()
            if (semantic) {
                emit(compute(s, query, semanticDone = false))
                delay(30)
            }
            emit(compute(s, query, semanticDone = true))
        }
    }.distinctUntilChanged()

    override fun history(): Flow<List<SearchHistoryEntry>> = world.both.map { (s, _) -> s.history.sortedByDescending { it.usedAt }.take(10) }.distinctUntilChanged()

    override suspend fun recordHistory(query: SearchQuery) {
        if (query.isEmpty) return
        world.update { s ->
            val rest = s.history.filterNot { it.query == query }
            val id = (s.history.maxOfOrNull { it.id } ?: 0) + 1
            s.copy(history = (listOf(SearchHistoryEntry(id, query, world.nowMs())) + rest).take(10))
        }
    }

    override suspend fun deleteHistory(id: Long?) = world.update { s -> s.copy(history = if (id == null) emptyList() else s.history.filterNot { it.id == id }) }

    override suspend fun saveAsAlbum(query: SearchQuery, name: String): Long {
        require(name.isNotBlank()) { "album name is blank" }
        var newId = 0L
        world.update { s ->
            newId = (s.albums.keys.maxOrNull() ?: 0) + 1
            s.copy(albums = s.albums + (newId to FakeAlbum(newId, AlbumType.SMART, name.trim(), query = query)))
        }
        return newId
    }
}

@Singleton
class FakeSimilarRepository @Inject constructor(private val world: FakeWorld) : SimilarRepository {

    private fun similarity(a: FakeMedia, b: FakeMedia): Float {
        if (a.duplicateOf == b.id || b.duplicateOf == a.id) return 0.98f
        if (a.burst != null && a.burst == b.burst) return 0.93f
        if (a.topic != b.topic) return 0f
        val jitter = (((a.id xor b.id) * 2654435761L) ushr 40 and 0xFF) / 255f
        return 0.62f + 0.25f * jitter
    }

    override suspend fun similarTo(refs: List<MediaRef>): SimilarResult {
        world.latency()
        require(refs.size <= 10) { "basis max 10" }
        val s = world.current
        val analyzed = world.analyzedIds(s)
        val coverage = AnalysisCoverage(analyzed.size, s.visible.size)
        val basis = refs.mapNotNull { s.byId[it.id] }
        if (basis.isEmpty() || basis.any { it.id !in analyzed }) {
            return SimilarResult(refs, emptyList(), emptyList(), emptyList(), coverage, available = false)
        }
        val basisIds = basis.map { it.id }.toSet()
        val scored = s.visible.asSequence()
            .filter { it.id in analyzed && it.id !in basisIds && world.accessible(s, it) }
            .map { m -> m to basis.maxOf { similarity(it, m) } }
            .filter { it.second >= 0.6f }
            .sortedByDescending { it.second }
            .take(300).toList()
        val first = basis.first()
        val originals = scored.filter { (m, sc) -> sc >= 0.95f && m.item.pixels > first.item.pixels }
            .map { (m, sc) -> OriginalCandidate(world.item(s, m), sc, m.item.pixels.toFloat() / first.item.pixels, m.item.sizeBytes.toFloat() / first.item.sizeBytes) }
        val originalIds = originals.map { it.item.ref.id }.toSet()
        val rest = scored.filter { it.first.id !in originalIds }
        val days = basis.map { it.item.dayKey }.toSet()
        val (same, other) = rest.partition { it.first.item.dayKey in days }
        return SimilarResult(
            basis = refs,
            originals = originals,
            sameDay = same.map { SimilarHit(world.item(s, it.first), it.second) },
            otherDays = other.groupBy { it.first.item.dayKey }.toSortedMap(reverseOrder())
                .map { (day, list) -> SimilarDayGroup(day, list.map { SimilarHit(world.item(s, it.first), it.second) }) },
            coverage = coverage,
            available = true,
        )
    }

    override suspend fun similarToExternal(uri: String): SimilarResult {
        // 밖에서 받은 사진: 가짜 세계에서는 아무 분석된 사진 하나를 기준으로 삼는다(저장하지 않음).
        val s = world.current
        val pick = world.analyzedIds(s).firstOrNull() ?: return SimilarResult(emptyList(), emptyList(), emptyList(), emptyList(), AnalysisCoverage(0, s.visible.size), false)
        return similarTo(listOf(s.byId.getValue(pick).item.ref)).copy(basis = emptyList())
    }

    override suspend fun previewRow(ref: MediaRef, limit: Int): List<MediaItem> {
        val r = similarTo(listOf(ref))
        return (r.originals.map { it.item } + r.sameDay.map { it.item } + r.otherDays.flatMap { g -> g.hits.map { it.item } }).take(limit)
    }
}
