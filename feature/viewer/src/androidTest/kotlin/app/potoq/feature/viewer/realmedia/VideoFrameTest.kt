package app.potoq.feature.viewer.realmedia

import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.feature.viewer.R
import app.potoq.feature.viewer.VideoAspect
import app.potoq.feature.viewer.VideoPlayerPage
import app.potoq.feature.viewer.VideoPoster
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * 동영상 틀(실제 media3 플레이어 + 실제 SurfaceView + 앱 설정 Coil 로더). 동영상마다:
 * - 재생 전 미리 보기 경계 = 표시 비율 상자(±3 px, JPEG 가장자리 번짐).
 * - 재생 누른 직후 ~1 s(첫 프레임 뒤 1 s 까지) 매 샘플: 보이는 무늬가 상자를 넘지 않고, 미리 보기가 있으면 상자와 같고,
 *   면에 프레임이 있으면 면 경계 = 상자(±1 px)·원은 둥글고·네 모서리 표지가 제자리. 매 vsync 면 경계도 적어 첫 프레임 뒤에는 상자만.
 * - 재생 중·끝난 뒤에도 같은 판정. 끝난 뒤 면은 마지막 프레임(진행 > 0.8).
 * 결과: filesDir/qa-out/VideoFrameTest-<case>/ (샘플 PNG·log.txt).
 */
@RunWith(Parameterized::class)
class VideoFrameTest(private val case: Case) {
    /**
     * @param priorW,priorH 목록 항목(MediaStore) 폭·높이로 쓸 값. API 29+ MediaStore 는 회전을 반영한 표시 크기를 주지만
     *   픽셀 비율(SAR)은 반영하지 않는다(저장 크기) → 플레이어 Format 이 고쳐야 한다.
     */
    data class Case(val name: String, val file: String, val poster: String, val displayW: Int, val displayH: Int, val priorW: Int, val priorH: Int) {
        val aspect: Float get() = displayW.toFloat() / displayH
        override fun toString() = name
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases() = listOf(
            Case("land", "video_land.mp4", "poster_land.jpg", 320, 180, 320, 180),
            Case("port", "video_port.mp4", "poster_port.jpg", 180, 320, 180, 320),
            Case("rot90", "video_rot90.mp4", "poster_rot90.jpg", 180, 320, 180, 320),
            Case("rot90_storedPrior", "video_rot90.mp4", "poster_rot90.jpg", 180, 320, 320, 180),
            Case("sar", "video_sar.mp4", "poster_sar.jpg", 320, 180, 240, 180),
        )

        const val FRAME_W_DP = 320
        const val FRAME_H_DP = 560
    }

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val host = FrameHost(FRAME_W_DP, FRAME_H_DP)
    private val ref = MediaRef(9_100L + cases().indexOf(case), MediaKind.VIDEO)
    private val testName get() = "VideoFrameTest-${case.name}"
    private val playLabel get() = rule.activity.getString(R.string.v_play)
    private val pauseLabel get() = rule.activity.getString(R.string.v_pause)
    private val log = mutableListOf<String>()
    private var saved = 0

    @Before fun setUp() {
        Fixtures.installLoader()
        Fixtures.posters[ref.id] = case.poster
        val video = Fixtures.file(case.file)
        Fixtures.file(case.poster)
        rule.setContent {
            host.Content {
                VideoPlayerPage(
                    key = ref,
                    uri = Uri.fromFile(video),
                    priorAspect = VideoAspect.of(case.priorW, case.priorH),
                    current = true,
                    exiting = false,
                    onTap = {},
                    poster = { VideoPoster(ref) },
                )
            }
        }
    }

    @After fun writeLog() = Fixtures.log(testName, log)

    /** 한 번의 관찰: 틀 창 픽셀 + 동영상 면(있으면). 좌표는 모두 틀 안. */
    private data class Sample(
        val atMs: Long,
        val atNanos: Long,
        /** 창에서 동영상 무늬 색 픽셀의 경계(미리 보기·Compose 가 그린 것만. SurfaceView 내용은 창에 없다). */
        val windowBox: Rect?,
        /** 창 상자 안이 미리 보기로 덮였는지(무늬 픽셀이 상자의 60% 이상). */
        val posterShown: Boolean,
        val surfaceRect: Rect?,
        val surface: VideoLook?,
    ) {
        val hasFrame: Boolean get() = surface != null && surface.blueFrac > 0.2f
    }

    private fun sample(t0: Long, tag: String): Sample {
        val expected = host.box(case.aspect)
        val win = host.capture(rule.activity)
        val winPx = win?.let(Pixels::of)
        val windowBox = winPx?.bbox { Palette.any(it, Palette.VIDEO) }
        val posterShown = winPx != null && winPx.count(expected) { Palette.any(it, Palette.VIDEO) } > 0.6f * expected.width() * expected.height()
        val sv = rule.activity.surfaceViews().firstOrNull()
        val svRect = sv?.let { v -> Copier.onMain { v.windowRect() } }?.let(host::local)
        val surfBmp = sv?.let(Copier::surface)
        val look = surfBmp?.let { VideoLook.of(Pixels.of(it)) }
        val s = Sample(SystemClock.uptimeMillis() - t0, System.nanoTime(), windowBox, posterShown, svRect, look)
        log += "$tag t=${s.atMs}ms window=$windowBox poster=$posterShown surface=$svRect look=$look"
        if (saved < 16) {
            win?.let { Fixtures.savePng(it.half(), testName, "%02d-%s-window".format(saved, tag)) }
            surfBmp?.let { Fixtures.savePng(it.half(), testName, "%02d-%s-surface".format(saved, tag)) }
            saved++
        }
        return s
    }

    /** 한 샘플의 위반(없으면 빈 목록). */
    private fun violations(s: Sample): List<String> {
        val expected = host.box(case.aspect)
        val out = mutableListOf<String>()
        if (s.windowBox != null && !s.windowBox.within(expected, 3)) out += "t=${s.atMs}: visible pattern ${s.windowBox} exceeds box $expected (stretched/full-frame)"
        if (s.posterShown && s.windowBox != null && !s.windowBox.near(expected, 3)) out += "t=${s.atMs}: poster ${s.windowBox} != box $expected"
        if (s.hasFrame) {
            val l = requireNotNull(s.surface)
            if (s.surfaceRect == null || !s.surfaceRect.near(expected, 1)) out += "t=${s.atMs}: surface ${s.surfaceRect} != box $expected while showing a frame"
            if (!l.round) out += "t=${s.atMs}: circle ratio ${l.circleRatio} frac ${l.circleFrac} (stretched frame)"
            if (!l.corners) out += "t=${s.atMs}: corner markers off (cropped/shifted frame)"
        }
        return out
    }

    private fun waitForPoster(): Sample {
        val t0 = SystemClock.uptimeMillis()
        var last: Sample? = null
        rule.waitUntil(10_000) {
            host.rect != null && sample(t0, "idle").also { last = it }.posterShown
        }
        return requireNotNull(last)
    }

    private fun click(label: String) = rule.onNodeWithContentDescription(label).performClick()

    private fun waitForLabel(label: String, timeoutMs: Long) =
        rule.waitUntil(timeoutMs) { rule.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty() }

    @Test fun posterAndSurfaceShareOneFrameBeforeDuringAndAfterPlayback() {
        val expected = run { waitForPoster(); host.box(case.aspect) }
        log += "frame=${host.rect} expected=$expected"
        val bad = mutableListOf<String>()

        // 재생 전: 미리 보기만(플레이어·면 없음), 경계 = 표시 비율 상자.
        val idle = sample(0, "idle")
        assertTrue("poster bounds ${idle.windowBox} != $expected", idle.windowBox != null && idle.windowBox.near(expected, 3))
        assertTrue("surface exists before play", rule.activity.surfaceViews().isEmpty())

        // 재생 직후 ~1 s: 매 샘플 + 매 vsync 면 경계.
        val geometry = SurfaceGeometryRecorder(rule.activity).apply { start() }
        click(playLabel)
        val t0 = SystemClock.uptimeMillis()
        val samples = mutableListOf<Sample>()
        var firstFrameAt: Long? = null
        rule.waitUntil(8_000) {
            val s = sample(t0, "play")
            samples += s
            if (s.hasFrame && firstFrameAt == null) firstFrameAt = s.atMs
            val f = firstFrameAt
            (f != null && s.atMs - f >= 1_000) || s.atMs > 6_000
        }
        geometry.stop()
        samples.forEach { bad += violations(it) }
        val first = samples.firstOrNull { it.hasFrame }
        if (first == null) bad += "no rendered frame within 6 s of Play"
        log += "samples=${samples.size} firstFrameAt=$firstFrameAt geometryFrames=${geometry.entries.size}"

        // 매 vsync: 면은 틀 안에만, 첫 프레임을 본 뒤에는 표시 비율 상자 그대로.
        val frameRect = Rect(0, 0, host.width, host.height)
        val firstNanos = first?.atNanos ?: Long.MAX_VALUE
        synchronized(geometry.entries) {
            geometry.entries.forEach { e ->
                e.rects.map(host::local).forEach { r ->
                    log += "vsync ${(e.atNanos - firstNanos) / 1_000_000}ms surface=$r"
                    if (!r.within(frameRect, 0)) bad += "vsync: surface $r outside frame"
                    if (e.atNanos >= firstNanos && !r.near(expected, 1)) bad += "vsync after first frame: surface $r != $expected"
                }
            }
        }

        // 재생 중: 미리 보기 경계(재생 전) = 면 경계.
        val playing = samples.last()
        if (playing.surfaceRect == null || !playing.surfaceRect.near(requireNotNull(idle.windowBox), 3)) {
            bad += "poster bounds ${idle.windowBox} vs surface ${playing.surfaceRect} during play"
        }

        // 끝난 뒤: 마지막 프레임이 같은 틀에 남는다.
        waitForLabel(playLabel, 10_000)
        val end = sample(t0, "ended")
        bad += violations(end)
        if (!end.hasFrame) bad += "ended: surface shows no frame"
        if ((end.surface?.progress ?: 0f) < 0.8f) bad += "ended: progress ${end.surface?.progress} (expected last frame)"
        if (end.surfaceRect == null || !end.surfaceRect.near(expected, 1)) bad += "ended: surface ${end.surfaceRect} != $expected"

        log += bad.map { "VIOLATION $it" }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun replayAfterEndRestartsAndIconFollowsPlayIntent() {
        waitForPoster()
        val bad = mutableListOf<String>()
        val t0 = SystemClock.uptimeMillis()

        // 누르는 즉시 "멈춤" 아이콘(재생 의도), 첫 프레임 전이라도.
        click(playLabel)
        waitForLabel(pauseLabel, 1_000)
        rule.waitUntil(6_000) { sample(t0, "start").let { it.hasFrame && (it.surface?.progress ?: 0f) > 0.15f } }

        // 멈춤: 아이콘은 "재생", 화면은 그 자리에 멈춘다.
        click(pauseLabel)
        waitForLabel(playLabel, 1_000)
        val p1 = sample(t0, "paused").surface?.progress
        val pauseAt = SystemClock.uptimeMillis()
        rule.waitUntil(2_000) { SystemClock.uptimeMillis() - pauseAt > 700 }
        val p2 = sample(t0, "paused+700").surface?.progress
        if (p1 == null || p2 == null || kotlin.math.abs(p2 - p1) > 0.05f) bad += "paused but progress moved $p1 -> $p2"

        // 이어 재생 → 끝까지. 끝나면 아이콘 "재생", 마지막 프레임.
        click(playLabel)
        waitForLabel(pauseLabel, 1_000)
        waitForLabel(playLabel, 10_000)
        val end = sample(t0, "ended")
        if ((end.surface?.progress ?: 0f) < 0.8f) bad += "ended at progress ${end.surface?.progress}"

        // 끝난 뒤 재생 = 처음부터. 아이콘은 바로 "멈춤".
        click(playLabel)
        waitForLabel(pauseLabel, 1_000)
        val replay = mutableListOf<Sample>()
        val replayAt = SystemClock.uptimeMillis()
        rule.waitUntil(5_000) {
            replay += sample(t0, "replay")
            val done = replay.size >= 3 && replay.any { (it.surface?.progress ?: 1f) < 0.4f } && (replay.last().surface?.progress ?: 0f) > 0.5f
            done || SystemClock.uptimeMillis() - replayAt > 3_500
        }
        val minP = replay.mapNotNull { it.surface?.progress }.minOrNull()
        if (minP == null || minP > 0.4f) bad += "replay did not restart: min progress $minP"
        replay.forEach { bad += violations(it) }

        log += bad.map { "VIOLATION $it" }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }
}
