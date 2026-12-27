package app.potoq.feature.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomStepsTest {
    // 세로 화면 1080×2340(갤럭시 S25 비율 근사).
    private val vw = 1080f
    private val vh = 2340f

    private fun cycle(cover: Float, steps: Int): List<Float> {
        var z = 1f
        return List(steps) { ZoomSteps.next(z, cover).also { z = it } }
    }

    @Test fun landscapeOnPortrait_fitCoverTwiceCoverFit() {
        // 4000×3000 가로 사진: 맞춤은 폭 기준, 꽉 채움은 높이 == 화면 높이.
        val cover = ZoomSteps.coverRatio(4000f, 3000f, vw, vh)
        val fitScale = vw / 4000f
        assertEquals(vh, 3000f * fitScale * cover, 0.5f) // 꽉 채움에서 사진 높이 == 화면 높이
        assertEquals(listOf(cover, 2f * cover, 1f), cycle(cover, 3))
    }

    @Test fun coverIsSameForOriginalOrFittedSize() {
        // 원본 크기로 재든 맞춤 크기로 재든 같다(해상도와 무관).
        val fitted = ZoomSteps.coverRatio(1080f, 810f, vw, vh)
        assertEquals(ZoomSteps.coverRatio(4000f, 3000f, vw, vh), fitted, 1e-4f)
    }

    @Test fun portraitNearScreenAspect_skipsCover() {
        // 3000×6000(1:2) 세로 사진 on 1080×2340(1:2.17): cover ≈ 1.08 < 1.2 → 맞춤 → 2×cover → 맞춤.
        val cover = ZoomSteps.coverRatio(3000f, 6000f, vw, vh)
        assertTrue(cover < ZoomSteps.SKIP_COVER_BELOW)
        assertEquals(listOf(2f * cover, 1f, 2f * cover), cycle(cover, 3))
    }

    @Test fun panorama_reachesTwiceCoverAndMaxAllowsIt() {
        // 12000×1500 파노라마: cover ≈ 17.3.
        val cover = ZoomSteps.coverRatio(12000f, 1500f, vw, vh)
        assertEquals(vh / 1500f / (vw / 12000f), cover, 1e-3f)
        assertEquals(listOf(cover, 2f * cover, 1f), cycle(cover, 3))
        assertTrue(ZoomSteps.requiredMaxZoom(cover) >= 2f * cover)
    }

    @Test fun tinyImage_sameRuleAsLargeOne() {
        // 120×90 작은 사진도 비율만 보므로 4000×3000 과 같은 단계.
        val tiny = ZoomSteps.coverRatio(120f, 90f, vw, vh)
        assertEquals(ZoomSteps.coverRatio(4000f, 3000f, vw, vh), tiny, 1e-4f)
        assertEquals(listOf(tiny, 2f * tiny, 1f), cycle(tiny, 3))
    }

    @Test fun afterPinch_goesToNextStepAbove() {
        val cover = ZoomSteps.coverRatio(4000f, 3000f, vw, vh) // ≈ 2.89
        assertEquals(cover, ZoomSteps.next(1.5f, cover), 0f) // 맞춤과 cover 사이 → cover
        assertEquals(2f * cover, ZoomSteps.next(cover * 1.01f, cover), 0f) // 거의 cover → 2×cover
        assertEquals(2f * cover, ZoomSteps.next(4f, cover), 0f) // cover 와 2×cover 사이 → 2×cover
        assertEquals(1f, ZoomSteps.next(2f * cover, cover), 0f) // 이미 2×cover → 맞춤
        assertEquals(1f, ZoomSteps.next(12f, cover), 0f) // 그 위 → 맞춤
        assertEquals(cover, ZoomSteps.next(0.9f, cover), 0f) // 맞춤보다 작게(되튐 중) → cover
    }

    @Test fun unknownSizeTreatsCoverAsFit() {
        assertEquals(1f, ZoomSteps.coverRatio(0f, 0f, vw, vh), 0f)
        assertEquals(listOf(2f, 1f), cycle(1f, 2))
    }
}
