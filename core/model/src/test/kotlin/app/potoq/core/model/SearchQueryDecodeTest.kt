package app.potoq.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.9.3 전에 저장한 질의(검색 저장 앨범 `query_json`, 최근 검색)도 읽힌다: filter 에 surface 가 없으면 SEARCH. */
class SearchQueryDecodeTest {
    @Test fun oldJsonWithoutSurfaceReadsAsSearch() {
        val q = SearchQuery.decode("""{"text":"눈사람","filter":{"kinds":["VIDEO"],"includeArchived":true}}""")
        assertEquals(SearchQuery(text = "눈사람", filter = SearchQuery.DEFAULT_FILTER.copy(kinds = setOf(KindChip.VIDEO))), q)
    }

    @Test fun oldJsonWithoutFilterIsEmptyConditions() {
        assertTrue(SearchQuery.decode("""{"text":""}""").isEmpty)
    }

    @Test fun roundTrip() {
        val q = SearchQuery(text = "a", filter = SearchQuery.DEFAULT_FILTER.copy(photosOnly = true), sort = SearchSort.DATE)
        assertEquals(q, SearchQuery.decode(q.encode()))
    }
}
