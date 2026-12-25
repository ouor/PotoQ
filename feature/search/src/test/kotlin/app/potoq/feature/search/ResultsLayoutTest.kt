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
import app.potoq.core.model.SearchSort
import app.potoq.core.ui.grid.GridStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** S2-02 관련도순 평평한 격자, S2-03 열 단계. */
class ResultsLayoutTest {
    private fun hit(id: Long, day: Int, score: Float) = SearchHit(
        MediaItem(MediaRef(id, MediaKind.IMAGE), 0L, day, 1, 1, 1L, null, false, MediaSource.CAMERA, "image/jpeg"),
        score = score,
        matched = emptySet(),
    )

    private fun result(q: SearchQuery) = SearchResult(
        q, SearchPhase.COMPLETE,
        listOf(SearchGroup(1, listOf(hit(1, 1, 0.9f), hit(2, 1, 0.4f)), 0.9f), SearchGroup(2, listOf(hit(3, 2, 0.7f)), 0.7f)),
        emptyList(), AnalysisCoverage(1, 1), true,
    )

    @Test
    fun relevanceIsOneGridBestFirst() {
        val flat = flatByScore(result(SearchQuery("바다", sort = SearchSort.RELEVANCE)))!!
        assertEquals(listOf(1L, 3L, 2L), flat.map { it.item.ref.id })
    }

    @Test
    fun dateOrderAndConditionOnlyKeepDayGroups() {
        assertNull(flatByScore(result(SearchQuery("바다", sort = SearchSort.DATE))))
        assertNull(flatByScore(result(SearchQuery("", sort = SearchSort.RELEVANCE))))
    }

    @Test
    fun pinchStepsStayWithin3To6() {
        assertEquals(GridStep.LARGE, GridStep.DEFAULT.resultsZoomIn())
        assertEquals(GridStep.LARGE, GridStep.LARGE.resultsZoomIn())
        assertEquals(GridStep.SMALL, GridStep.DEFAULT.resultsZoomOut())
        assertEquals(GridStep.SMALL, GridStep.SMALL.resultsZoomOut())
    }
}
