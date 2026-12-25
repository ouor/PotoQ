package app.potoq.feature.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZoomMathTest {
    @Test fun percentUsesOriginalSizeNotDecodedBitmap() {
        // 4000×3000 원본을 1440 폭에 맞춤 → 화면 긴 변 1440 → 36%. 줄여 읽은 512px 비트맵이어도 화면 긴 변은 같다.
        assertEquals(36, ZoomMath.percent(true, ZoomMath.originalScale(1440f, 4000)))
        // 2.78배 확대 → 거의 100%.
        assertEquals(100, ZoomMath.percent(true, ZoomMath.originalScale(4000f, 4000)))
    }

    @Test fun badgeShowsForEveryKnownSizeWhileZoomed() {
        // 가짜 라이브러리(폭·높이 있음)도 확대 중이면 숫자가 있다(QA: 표지가 안 뜸).
        for (orig in listOf(640, 1920, 4000, 12000)) {
            assertEquals(true, ZoomMath.percent(true, ZoomMath.originalScale(2000f, orig)) != null)
        }
        assertNull(ZoomMath.percent(false, ZoomMath.originalScale(2000f, 4000)))
        assertNull(ZoomMath.percent(true, ZoomMath.originalScale(2000f, null))) // 다른 앱 파일
        assertNull(ZoomMath.percent(true, ZoomMath.originalScale(0f, 4000))) // 배치 전
    }

    @Test fun doubleTapGoesToActualSizeOrTwice() {
        assertEquals(4000f / 1440f, ZoomMath.doubleTapZoom(1440f / 4000f, 8f), 1e-4f)
        assertEquals(2f, ZoomMath.doubleTapZoom(1440f / 640f, 8f), 0f) // 작은 사진
        assertEquals(2f, ZoomMath.doubleTapZoom(null, 8f), 0f) // 원본 모름
        assertEquals(8f, ZoomMath.doubleTapZoom(1440f / 16000f, 8f), 0f) // 아주 큰 사진
    }
}
