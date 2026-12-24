package app.potoq.core.ml.ocr

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class OcrTilingTest {
    private fun quad(cy: Float, h: Float = 30f) = DbPostprocess.Quad(floatArrayOf(10f, cy - h / 2, 200f, cy - h / 2, 200f, cy + h / 2, 10f, cy + h / 2), 0.9f)

    @Test fun normalImageIsOneTile() {
        assertThat(OcrTiling.tiles(960, 720)).containsExactly(OcrTiling.Tile(0, 720, 0, 720))
        assertThat(OcrTiling.tiles(540, 810)).hasSize(1)
    }

    @Test fun tallCaptureTilesCoverAndOwnEachLineOnce() {
        val w = 960
        val h = 4096
        val tiles = OcrTiling.tiles(w, h)
        assertThat(tiles.size).isAtLeast(5)
        assertThat(tiles.first().y0).isEqualTo(0)
        assertThat(tiles.last().y1).isEqualTo(h)
        tiles.forEach { assertThat(it.y1 - it.y0).isEqualTo(w) }
        tiles.zipWithNext().forEach { (a, b) ->
            assertThat(a.ownTo).isEqualTo(b.ownFrom)
            assertThat(a.y1 - b.y0).isAtLeast(w / 4 - 2) // 겹침
        }
        // 모든 줄(높이 ≤ 겹침/2… 넉넉히 60px)은 정확히 한 조각이 맡고, 그 조각 안에 온전히 들어간다.
        var y = 30f
        while (y < h - 30) {
            val q = quad(y, 60f)
            val owners = tiles.filter { OcrTiling.owns(it, q) }
            assertThat(owners).hasSize(1)
            val t = owners.single()
            assertThat(y - 30 >= t.y0 && y + 30 <= t.y1).isTrue()
            y += 7f
        }
    }

    @Test fun shiftMovesOnlyY() {
        val q = OcrTiling.shifted(quad(100f), 500)
        assertThat(q.pts[0]).isEqualTo(10f)
        assertThat(q.pts[1]).isEqualTo(585f)
    }
}
