package app.potoq.feature.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoFitTest {
    @Test fun landscapeOnPortraitIsLetterboxedNotStretched() {
        val a = VideoFit.aspect(1920, 1080)!!
        val (w, h) = VideoFit.fit(a, 1080f, 2340f)
        assertEquals(1080f, w, 0.01f)
        assertEquals(607.5f, h, 0.01f)
    }

    @Test fun portraitVideoOnLandscapeIsPillarboxed() {
        // 세로로 찍은 동영상: 디코더가 회전을 적용해 1080×1920 으로 알려 준다.
        val (w, h) = VideoFit.fit(VideoFit.aspect(1080, 1920)!!, 2340f, 1080f)
        assertEquals(607.5f, w, 0.01f)
        assertEquals(1080f, h, 0.01f)
    }

    @Test fun unappliedRotationSwapsAspect() {
        assertEquals(1080f / 1920f, VideoFit.aspect(1920, 1080, 1f, 90)!!, 1e-4f)
        assertEquals(1080f / 1920f, VideoFit.aspect(1920, 1080, 1f, 270)!!, 1e-4f)
        assertEquals(1920f / 1080f, VideoFit.aspect(1920, 1080, 1f, 180)!!, 1e-4f)
    }

    @Test fun nonSquarePixels() {
        // 720×576 PAL, 픽셀 비율 16:15 → 4:3.
        assertEquals(4f / 3f, VideoFit.aspect(720, 576, 16f / 15f)!!, 1e-3f)
        assertEquals(720f / 576f, VideoFit.aspect(720, 576, 0f)!!, 1e-4f) // 잘못된 값은 1
    }

    @Test fun unknownSize() {
        assertNull(VideoFit.aspect(0, 0))
    }
}
