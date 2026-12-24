package app.potoq.core.media.sync

import app.potoq.core.database.media.SourceCodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaPathsTest {
    @Test
    fun excludesAndroidAndHidden() {
        assertTrue(MediaPaths.isExcluded("Android/.Trash/com.sec.android.gallery3d/"))
        assertTrue(MediaPaths.isExcluded("Android/media/com.whatsapp/"))
        assertTrue(MediaPaths.isExcluded("Pictures/.thumbnails/"))
        assertFalse(MediaPaths.isExcluded("DCIM/Camera/"))
        assertFalse(MediaPaths.isExcluded(null))
    }

    @Test
    fun classifiesSources() {
        assertEquals(SourceCodes.CAMERA, MediaPaths.sourceOf("DCIM/Camera/"))
        assertEquals(SourceCodes.SCREENSHOT, MediaPaths.sourceOf("DCIM/Screenshots/"))
        assertEquals(SourceCodes.SCREENSHOT, MediaPaths.sourceOf("Pictures/Screenshots/"))
        assertEquals(SourceCodes.KAKAO, MediaPaths.sourceOf("Pictures/KakaoTalk/"))
        assertEquals(SourceCodes.DOWNLOAD, MediaPaths.sourceOf("Download/"))
        assertEquals(SourceCodes.OTHER, MediaPaths.sourceOf("Pictures/Instagram/"))
    }

    @Test
    fun screenshotAppFromName() {
        assertEquals("KakaoTalk", MediaPaths.screenshotApp("Screenshot_20231201_123456_KakaoTalk.jpg"))
        assertEquals("Chrome", MediaPaths.screenshotApp("Screenshot_20231201-123456_Chrome.png"))
        assertEquals("Coupang", MediaPaths.screenshotApp("Screenshot_20231201_123456123_Coupang.jpg"))
        assertNull(MediaPaths.screenshotApp("Screenshot_20231201-123456.png"))
        assertNull(MediaPaths.screenshotApp("IMG_0001.jpg"))
    }
}
