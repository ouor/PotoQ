package app.potoq.core.analysis.stage

import app.potoq.core.index.group.GroupingConfig
import app.potoq.core.ml.vector.QuantizedVector
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** S2-60: 3:1 이상만 조각, 조각은 긴 변을 빈틈없이 덮고(겹침 허용) 양 끝에 붙는다. tools/qa/coco_panorama.py 의 tiles() 와 같은 배치. */
class PanoramaTilesTest {
    @Test fun onlyWideImagesArePanoramas() {
        assertTrue(PanoramaTiles.isPanorama(3000, 1000))
        assertTrue(PanoramaTiles.isPanorama(1000, 4000))
        assertFalse(PanoramaTiles.isPanorama(2999, 1000))
        assertFalse(PanoramaTiles.isPanorama(4000, 3000))
        assertFalse(PanoramaTiles.isPanorama(0, 0))
    }

    @Test fun tilesCoverTheLongSideEdgeToEdge() {
        assertArrayEquals(intArrayOf(0, 1000, 2000), PanoramaTiles.offsets(3000, 1000))
        assertArrayEquals(intArrayOf(0, 900, 1800, 2700), PanoramaTiles.offsets(3700, 1000))
        for ((long, short) in listOf(3000 to 1000, 3701 to 1000, 12000 to 2000, 6000 to 1999)) {
            val o = PanoramaTiles.offsets(long, short)
            assertEquals(0, o.first())
            assertEquals(long - short, o.last())
            for (i in 1 until o.size) assertTrue("gap at $i for $long×$short", o[i] - o[i - 1] <= short)
        }
    }

    @Test fun veryLongStripsStopAtMaxTiles() {
        val o = PanoramaTiles.offsets(20000, 1000)
        assertEquals(PanoramaTiles.MAX_TILES, o.size)
        assertEquals(19000, o.last())
    }

    @Test fun detailKeepsTheShortSideAboveTwiceTheEmbedSide() {
        assertEquals(1345, PanoramaTiles.detailMaxSide(12000, 4000))
        assertEquals(1200, PanoramaTiles.detailMaxSide(1200, 400))
        assertEquals(4096, PanoramaTiles.detailMaxSide(60000, 1000))
    }

    /** 조각 하나가 정리 묶음의 중복(cos ≥ 0.97)을 만들지 못하고, 저장 노름 범위 안에 있다(아키텍처 리뷰 cycle2 m4). */
    @Test fun tileWeightStaysBelowDuplicateCosineAndInsideTheNormRange() {
        assertTrue(PanoramaTiles.TILE_WEIGHT < GroupingConfig().dupCosine)
        assertTrue(PanoramaTiles.TILE_WEIGHT >= QuantizedVector.MIN_NORM)
        val unit = FloatArray(QuantizedVector.DIM) { if (it == 0) 0.6f else if (it == 1) 0.8f else 0f }
        assertEquals(PanoramaTiles.TILE_WEIGHT, QuantizedVector.normOf(PanoramaTiles.weighted(unit)), 1e-5f)
    }
}
