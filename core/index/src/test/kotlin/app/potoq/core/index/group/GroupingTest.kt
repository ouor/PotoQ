package app.potoq.core.index.group

import app.potoq.core.index.quality.ImageQuality
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GroupingTest {
    private fun item(id: Long, t: Long, sharp: Float = 1f, px: Int = 100, hash: Long = 0) =
        GroupItem(id, t, 20261201, px, px, px.toLong() * 10, hash, sharp)

    @Test fun burstsChainNeighbours() {
        val items = listOf(item(1, 0), item(2, 60_000, sharp = 5f), item(3, 120_000), item(4, 10 * 60_000), item(5, 10 * 60_000 + 1000))
        val cos = { a: Long, b: Long -> if (setOf(a, b) == setOf(4L, 5L)) 0.5f else 0.95f }
        val g = CleanupGrouping().bursts(items, cos)
        assertThat(g.map { gr -> gr.members.map { it.mediaId } }).containsExactly(listOf(1L, 2L, 3L))
        assertThat(g.single().best.mediaId).isEqualTo(2L)
    }

    @Test fun duplicatesNeedBothConditions() {
        val items = mapOf(1L to item(1, 0, px = 100), 2L to item(2, 5, px = 200), 3L to item(3, 9, hash = -1L))
        val pairs = listOf(Triple(1L, 2L, 0.99f), Triple(1L, 3L, 0.99f))
        val g = CleanupGrouping().duplicates(items, pairs)
        assertThat(g.single().members.map { it.mediaId }).containsExactly(1L, 2L)
        assertThat(g.single().best.mediaId).isEqualTo(2L)
    }

    @Test fun qualityFeatures() {
        val w = 64
        val flat = IntArray(w * w) { 0xFF808080.toInt() }
        val checker = IntArray(w * w) { i -> if (((i % w) / 4 + (i / w) / 4) % 2 == 0) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }
        val f = ImageQuality.compute(flat, w, w)
        val c = ImageQuality.compute(checker, w, w)
        assertThat(f.sharpness).isWithin(1e-6f).of(0f)
        assertThat(c.sharpness).isGreaterThan(0.1f)
        assertThat(f.lumaMean).isWithin(0.01f).of(0.5f)
        assertThat(ImageQuality.hamming(ImageQuality.dHash(flat, w, w), ImageQuality.dHash(flat, w, w))).isEqualTo(0)
    }
}
