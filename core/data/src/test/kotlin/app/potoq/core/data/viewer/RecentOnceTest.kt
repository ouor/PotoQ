package app.potoq.core.data.viewer

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Test

class RecentOnceTest {
    private var now = 0L
    private var computed = 0
    private val once = RecentOnce<String, Int>(ttlMs = 2_000L) { now }

    private suspend fun get(key: String) = once.get(key) { delay(10); ++computed }

    @Test fun concurrentCallsForSameKeyComputeOnce() = runTest {
        val results = listOf(async { get("a") }, async { get("a") }).awaitAll()
        assertThat(results).containsExactly(1, 1)
        assertThat(computed).isEqualTo(1)
    }

    @Test fun otherKeyOrExpiredRecomputes() = runTest {
        get("a")
        get("b")
        assertThat(computed).isEqualTo(2)
        now = 1_999L
        assertThat(get("b")).isEqualTo(2)
        now = 4_000L
        assertThat(get("b")).isEqualTo(3)
    }
}
