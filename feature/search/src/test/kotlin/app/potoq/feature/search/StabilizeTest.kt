package app.potoq.feature.search

import app.potoq.core.model.AnalysisCoverage
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.model.MediaSource
import app.potoq.core.model.SearchGroup
import app.potoq.core.model.SearchHit
import app.potoq.core.model.SearchPhase
import app.potoq.core.model.SearchQuery
import app.potoq.core.model.SearchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 결과를 보는 동안 순서가 바뀌지 않고, 지운 사진만 빠진다(review android #4). */
class StabilizeTest {
    private val q = SearchQuery("영수증")

    private fun hit(id: Long, day: Int, fav: Boolean = false) = SearchHit(
        MediaItem(MediaRef(id, MediaKind.IMAGE), 0L, day, 1, 1, 1L, null, fav, MediaSource.CAMERA, "image/jpeg"),
        score = 0.5f,
        matched = emptySet(),
    )

    private fun result(phase: SearchPhase, vararg groups: Pair<Int, List<SearchHit>>, others: List<SearchHit> = emptyList()) =
        SearchResult(q, phase, groups.map { (d, h) -> SearchGroup(d, h, 0.5f) }, others, AnalysisCoverage(1, 2), true)

    private fun SearchResult.ids() = groups.flatMap { g -> g.hits.map { it.item.ref.id } } + others.map { it.item.ref.id }

    @Test
    fun newOrderAndNewHitsAreIgnored() {
        val base = result(SearchPhase.COMPLETE, 1 to listOf(hit(1, 1), hit(2, 1)), 2 to listOf(hit(3, 2)))
        val latest = result(SearchPhase.COMPLETE, 2 to listOf(hit(9, 2), hit(3, 2)), 1 to listOf(hit(2, 1), hit(1, 1)))
        assertEquals(listOf(1L, 2L, 3L), stabilize(base, latest).ids())
    }

    @Test
    fun removedPhotosDropAndEmptyGroupsGo() {
        val base = result(SearchPhase.COMPLETE, 1 to listOf(hit(1, 1), hit(2, 1)), 2 to listOf(hit(3, 2)), others = listOf(hit(4, 3)))
        val latest = result(SearchPhase.COMPLETE, 1 to listOf(hit(2, 1)), others = listOf(hit(4, 3)))
        val s = stabilize(base, latest)
        assertEquals(listOf(2L, 4L), s.ids())
        assertEquals(1, s.groups.size)
    }

    @Test
    fun partialAfterBaseIsIgnored() {
        val base = result(SearchPhase.COMPLETE, 1 to listOf(hit(1, 1), hit(2, 1)))
        val partial = result(SearchPhase.PARTIAL, 1 to listOf(hit(2, 1)))
        assertSame(base, stabilize(base, partial))
    }

    @Test
    fun itemDetailsComeFromLatest() {
        val base = result(SearchPhase.COMPLETE, 1 to listOf(hit(1, 1)))
        val latest = result(SearchPhase.COMPLETE, 1 to listOf(hit(1, 1, fav = true)))
        assertTrue(stabilize(base, latest).groups.single().hits.single().item.isFavorite)
    }
}
