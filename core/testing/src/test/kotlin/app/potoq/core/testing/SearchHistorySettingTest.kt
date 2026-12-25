package app.potoq.core.testing

import app.potoq.core.model.SearchQuery
import app.potoq.core.testing.fake.FakeDomain
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** S2-41: 최근 검색 저장을 끄면 기록이 지워지고 새로 쌓이지 않는다. 다시 켜면 쌓인다. */
class SearchHistorySettingTest {
    @Test
    fun turningOffClearsAndStopsRecording() = runTest {
        val f = FakeDomain()
        f.search.recordHistory(SearchQuery("바다"))
        assertTrue(f.search.history().first().isNotEmpty())

        f.settings.update { it.copy(saveSearchHistory = false) }
        assertTrue(f.search.history().first().isEmpty())
        f.search.recordHistory(SearchQuery("산"))
        assertTrue(f.search.history().first().isEmpty())

        f.settings.update { it.copy(saveSearchHistory = true) }
        f.search.recordHistory(SearchQuery("산"))
        assertEquals(listOf("산"), f.search.history().first().map { it.query.text })
    }

    @Test
    fun turningOffReturnsWipedCountAndNothingComesBack() = runTest {
        val f = FakeDomain()
        f.search.recordHistory(SearchQuery("바다"))
        f.search.recordHistory(SearchQuery("고양이"))
        val before = f.search.history().first().size
        assertTrue(before >= 2)

        assertEquals(before, f.settings.setSaveSearchHistory(false))
        assertEquals(0, f.settings.setSaveSearchHistory(false))
        assertEquals(0, f.settings.setSaveSearchHistory(true))
        assertTrue(f.search.history().first().isEmpty())
    }
}
