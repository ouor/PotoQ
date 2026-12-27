package app.potoq.feature.viewer.realmedia

import android.net.Uri
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.potoq.core.media.motion.MotionProbe
import app.potoq.core.model.MotionVideo
import app.potoq.feature.viewer.MotionOverlay
import app.potoq.feature.viewer.ZoomablePhoto
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.FileInputStream

/**
 * 움직이는 사진(motion.jpg: 320×240 주황 사진 + XMP + 뒤에 붙은 1.5 s MP4, 파란 무늬·움직이는 하늘색 네모).
 * 뷰어와 같은 겹: 사진 페이지 안 [ZoomablePhoto] 위에 [MotionOverlay](TextureView). 저장소 판별기([MotionProbe])로 구간을 찾는다.
 * - 재생 중 사진 경계 안에서 동영상이 보이고(파란 픽셀) 시간이 지나며 바뀐다(하늘색 네모가 움직인다).
 * - 동영상 경계 = 사진 경계, 원이 둥글다(늘어나지 않음).
 * - 끝나면 onEnd → 다시 사진.
 */
@RunWith(AndroidJUnit4::class)
class MotionPhotoTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val host = FrameHost(320, 560)
    private val testName = "MotionPhotoTest"
    private val log = mutableListOf<String>()

    @After fun writeLog() = Fixtures.log(testName, log)

    @Test fun overlayPlaysVisiblyInsidePhotoBoundsAndReturnsToStill() {
        Fixtures.installLoader()
        val file = Fixtures.file("motion.jpg")
        val range = FileInputStream(file).channel.use { MotionProbe.probe(it) }
        assertNotNull("motion parser found no video in motion.jpg", range)
        range!!
        assertEquals("video runs to end of file", file.length(), range.offset + range.length)
        val head = file.readBytes().copyOfRange(range.offset.toInt() + 4, range.offset.toInt() + 8)
        assertEquals("ftyp", String(head, Charsets.US_ASCII))
        log += "range=$range size=${file.length()}"

        var playing by mutableStateOf(false)
        val ended = java.util.concurrent.atomic.AtomicBoolean(false)
        val uri = Uri.fromFile(file)
        rule.setContent {
            host.Content {
                ZoomablePhoto(uri, placeholderKey = null, onTap = {}, fit = playing)
                if (playing) MotionOverlay(uri, MotionVideo(range.offset, range.length), onEnd = { ended.set(true); playing = false })
            }
        }

        // 사진(주황)이 4:3 상자에 맞춰 보인다.
        rule.waitUntil(10_000) { host.rect != null && host.capture(rule.activity)?.let(Pixels::of)?.bbox { Palette.near(it, Palette.ORANGE) } != null }
        rule.waitForIdle()
        val box = host.box(320f / 240f)
        val still = requireNotNull(host.capture(rule.activity))
        Fixtures.savePng(still.half(), testName, "00-still")
        val stillBox = Pixels.of(still).bbox { Palette.any(it, Palette.STILL) }
        log += "frame=${host.rect} box=$box stillBox=$stillBox"
        assertTrue("still bounds $stillBox != $box", stillBox != null && stillBox.near(box, 3))

        rule.runOnIdle { playing = true }
        val t0 = SystemClock.uptimeMillis()
        data class S(val at: Long, val blue: Float, val videoBox: android.graphics.Rect?, val look: VideoLook)
        val samples = mutableListOf<S>()
        var n = 0
        rule.waitUntil(8_000) {
            val bmp = host.capture(rule.activity)
            if (bmp != null) {
                val px = Pixels.of(bmp)
                val inBox = Pixels.of(bmp.crop(box))
                val s = S(SystemClock.uptimeMillis() - t0, VideoLook.of(inBox).blueFrac, px.bbox { Palette.near(it, Palette.BLUE) }, VideoLook.of(inBox))
                samples += s
                log += "t=${s.at} blue=${s.blue} videoBox=${s.videoBox} look=${s.look}"
                if (n < 20 && n % 2 == 0) Fixtures.savePng(bmp.half(), testName, "%02d-play".format(n + 1))
                n++
            }
            ended.get()
        }
        rule.waitForIdle()

        val bad = mutableListOf<String>()
        val visible = samples.filter { it.blue > 0.5f }
        if (visible.isEmpty()) bad += "video never visible over the photo (max blue ${samples.maxOfOrNull { it.blue }})"
        val progress = visible.mapNotNull { it.look.progress }
        if (progress.isEmpty() || progress.max() - progress.min() < 0.3f) bad += "video pixels did not change over time: progress $progress"
        visible.forEach { s ->
            if (s.videoBox == null || !s.videoBox.near(box, 3)) bad += "t=${s.at}: video bounds ${s.videoBox} != photo box $box"
            if (!s.look.round) bad += "t=${s.at}: stretched video (circle ${s.look.circleRatio})"
        }

        // 끝: 사진으로 돌아온다(파랑 없음, 주황 상자).
        val after = requireNotNull(host.capture(rule.activity))
        Fixtures.savePng(after.half(), testName, "99-after")
        val afterPx = Pixels.of(after)
        val afterBox = afterPx.bbox { Palette.any(it, Palette.STILL) }
        val afterBlue = VideoLook.of(Pixels.of(after.crop(box))).blueFrac
        if (afterBox == null || !afterBox.near(box, 3) || afterBlue > 0.05f) bad += "after end: still $afterBox blue $afterBlue"

        log += bad.map { "VIOLATION $it" }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }
}
