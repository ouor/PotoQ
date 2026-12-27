package app.potoq.feature.viewer.realmedia

import android.graphics.Rect
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import app.potoq.feature.viewer.ZoomablePhoto
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import kotlin.math.abs

/**
 * 두 번 탭 단계(실제 telephoto + 앱 설정 Coil 로더, 앱 전용 파일 uri). 틀 300×500 dp(비율 0.6).
 * 규칙(사용자 요구, 구현과 따로 적는다): 맞춤 → 꽉 채움(긴 축 기준, 빈 띠 없음) → 꽉 채움 × 2 → 맞춤.
 * 꽉 채움이 맞춤의 1.2 배 미만(화면 비율과 거의 같은 사진)이면 꽉 채움 단계는 건너뛴다.
 * 배율은 사진 가운데 빨간 원의 화면 지름(가로)으로 잰다: 원본 해상도와 무관하게 비율만으로 정해져야 한다.
 */
@RunWith(Parameterized::class)
class DoubleTapStepsTest(private val case: Case) {
    data class Case(val name: String, val file: String, val w: Int, val h: Int) {
        override fun toString() = name
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases() = listOf(
            Case("landscape", "photo_land.jpg", 320, 180),
            Case("tall", "photo_tall.jpg", 120, 320),
            Case("nearScreen", "photo_916.jpg", 180, 320),
        )

        const val SKIP_COVER_BELOW = 1.2f
    }

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val host = FrameHost(300, 500)
    private val testName get() = "DoubleTapStepsTest-${case.name}"
    private val log = mutableListOf<String>()

    @After fun writeLog() = Fixtures.log(testName, log)

    private data class Look(val diameter: Int, val bounds: Rect?, val covered: Boolean)

    private fun look(step: String): Look {
        val bmp = requireNotNull(host.capture(rule.activity))
        Fixtures.savePng(bmp.half(), testName, step)
        val p = Pixels.of(bmp)
        val red = { c: Int -> Palette.near(c, Palette.RED) }
        val d = p.run(p.w / 2, p.h / 2, true, red)
        val bounds = p.bbox { Palette.any(it, Palette.PHOTO) }
        // 빈 띠 없음: 가장자리에서 2 px 안쪽 네 줄이 모두 사진 색.
        val photo = { c: Int -> Palette.any(c, Palette.PHOTO) }
        val edges = listOf(Rect(0, 2, p.w, 3), Rect(0, p.h - 3, p.w, p.h - 2), Rect(2, 0, 3, p.h), Rect(p.w - 3, 0, p.w - 2, p.h))
        val covered = edges.all { r -> p.count(r, photo) >= 0.98f * r.width() * r.height() }
        return Look(d, bounds, covered).also { log += "$step d=${it.diameter} bounds=${it.bounds} covered=${it.covered}" }
    }

    private fun doubleTapCenter() {
        rule.onNodeWithTag(FRAME_TAG).performTouchInput { doubleClick(center) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
    }

    @Test fun doubleTapStepsFitCoverTwiceCoverFit() {
        Fixtures.installLoader()
        val uri = Uri.fromFile(Fixtures.file(case.file))
        rule.setContent { host.Content { ZoomablePhoto(uri, placeholderKey = null, onTap = {}) } }

        val fit = host.let {
            rule.waitUntil(10_000) { it.rect != null && it.capture(rule.activity)?.let(Pixels::of)?.bbox { c -> Palette.near(c, Palette.GREEN) } != null }
            rule.waitForIdle()
            it.box(case.w.toFloat() / case.h)
        }
        val fw = host.width.toFloat(); val fh = host.height.toFloat()
        val cover = maxOf(fw / case.w, fh / case.h) / minOf(fw / case.w, fh / case.h)
        val steps = (if (cover < SKIP_COVER_BELOW) listOf(2f * cover) else listOf(cover, 2f * cover)) + 1f
        log += "frame=${host.rect} fitBox=$fit cover=$cover steps=$steps"

        val bad = mutableListOf<String>()
        val base = look("0-fit")
        if (base.bounds == null || !base.bounds.near(fit, 3)) bad += "fit: bounds ${base.bounds} != $fit"
        if (base.diameter <= 0) bad += "fit: centre circle not found"

        steps.forEachIndexed { i, target ->
            doubleTapCenter()
            val l = look("${i + 1}-x${"%.2f".format(target)}")
            val scale = l.diameter.toFloat() / base.diameter
            if (abs(scale - target) > 0.04f * target + 2f / base.diameter) bad += "step ${i + 1}: scale $scale, want $target"
            if (target > 1f && target >= cover * 0.99f && !l.covered) bad += "step ${i + 1}: empty band at x$target (not covering the frame)"
            if (target == 1f && (l.bounds == null || !l.bounds.near(fit, 3))) bad += "back to fit: bounds ${l.bounds} != $fit"
        }

        log += bad.map { "VIOLATION $it" }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }
}
