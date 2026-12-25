package app.potoq.core.media.share

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Test

class PreparedCachePolicyTest {
    private val base = Files.createTempDirectory("prepared").toFile()
    private val share = File(base, "share")
    private val pdf = File(base, "pdf")
    private val now = 10L * 24 * 3_600_000

    @After fun tearDown() { base.deleteRecursively() }

    private fun session(name: String, bytes: Int, ageMs: Long): File =
        File(share, name).apply { mkdirs(); File(this, "a.jpg").apply { writeBytes(ByteArray(bytes)); setLastModified(now - ageMs) } }

    private fun pdfFile(name: String, bytes: Int, ageMs: Long): File =
        File(pdf, name).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(bytes)); setLastModified(now - ageMs) }

    @Test fun olderThanMaxAgeGoes() {
        val old = session("1", 10, 25 * 3_600_000L)
        val fresh = session("2", 10, 3_600_000L)
        val oldPdf = pdfFile("p1.pdf", 10, 48 * 3_600_000L)
        val r = PreparedCachePolicy.prune(listOf(share, pdf), now, 24 * 3_600_000L, 1_000)
        assertThat(r.deleted).isEqualTo(2)
        assertThat(old.exists()).isFalse()
        assertThat(oldPdf.exists()).isFalse()
        assertThat(fresh.exists()).isTrue()
    }

    @Test fun overCapRemovesOldestButKeepsCurrent() {
        val a = session("1", 400, 3_000)
        val b = pdfFile("p.pdf", 400, 2_000)
        val current = session("3", 400, 1_000)
        val r = PreparedCachePolicy.prune(listOf(share, pdf), now, 24 * 3_600_000L, 500, keep = File(current, "a.jpg"))
        assertThat(a.exists()).isFalse()
        assertThat(b.exists()).isFalse()
        assertThat(current.exists()).isTrue()
        assertThat(r.leftBytes).isEqualTo(400)
    }

    @Test fun missingRootsAreFine() {
        assertThat(PreparedCachePolicy.prune(listOf(File(base, "none")), now, 1, 1).deleted).isEqualTo(0)
    }

    @Test fun overCapNeverEvictsEntriesInsideGrace() {
        val old = session("1", 400, 2 * 3_600_000L)
        val reading = session("2", 400, 60_000L)
        val current = session("3", 400, 1_000L)
        val r = PreparedCachePolicy.prune(listOf(share, pdf), now, 24 * 3_600_000L, 500, keep = current, graceMs = 3_600_000L)
        assertThat(old.exists()).isFalse()
        assertThat(reading.exists()).isTrue()
        assertThat(current.exists()).isTrue()
        assertThat(r.leftBytes).isEqualTo(800)
    }
}
