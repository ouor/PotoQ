package app.potoq.feature.viewer

import app.potoq.feature.viewer.VideoEvent.Cover
import app.potoq.feature.viewer.VideoEvent.Ended
import app.potoq.feature.viewer.VideoEvent.Error
import app.potoq.feature.viewer.VideoEvent.FirstFrame
import app.potoq.feature.viewer.VideoEvent.Leave
import app.potoq.feature.viewer.VideoEvent.Pause
import app.potoq.feature.viewer.VideoEvent.Play
import app.potoq.feature.viewer.VideoEvent.PlayWhenReady
import app.potoq.feature.viewer.VideoEvent.SurfaceLost
import app.potoq.feature.viewer.VideoUi.Failed
import app.potoq.feature.viewer.VideoUi.Idle
import app.potoq.feature.viewer.VideoUi.Preparing
import app.potoq.feature.viewer.VideoUi.Showing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoPlaybackTest {
    private fun run(start: VideoUi, vararg events: VideoEvent) = events.fold(start, ::reduce)

    @Test fun playStartsPreparingWithPosterCover() {
        val s = reduce(Idle, Play)
        assertEquals(Preparing(playWhenReady = true), s)
        assertTrue(s.isActive)
        assertTrue(s.coverVisible)
        assertTrue(s.showsPause)
    }

    @Test fun idleShowsPlayAndNoPlayer() {
        assertFalse(Idle.isActive)
        assertTrue(Idle.coverVisible)
        assertFalse(Idle.showsPause)
    }

    @Test fun firstFrameUncoversKeepingIntent() {
        assertEquals(Showing(true, ended = false), run(Idle, Play, FirstFrame))
        assertFalse(run(Idle, Play, FirstFrame).coverVisible)
        assertEquals(Showing(false, ended = false), run(Idle, Play, Pause, FirstFrame))
    }

    @Test fun firstFrameIgnoredOutsidePreparing() {
        assertEquals(Idle, reduce(Idle, FirstFrame))
        assertEquals(Failed, reduce(Failed, FirstFrame))
        assertEquals(Showing(false, true), reduce(Showing(false, true), FirstFrame))
    }

    @Test fun buttonFollowsIntentNotBuffering() {
        // 버퍼링은 playWhenReady 를 바꾸지 않는다: 버튼이 그대로.
        val s = run(Idle, Play, FirstFrame)
        assertTrue(s.showsPause)
        assertEquals(Showing(false, false), reduce(s, PlayWhenReady(false)))
        assertEquals(Preparing(false), reduce(Preparing(true), PlayWhenReady(false)))
        assertEquals(Idle, reduce(Idle, PlayWhenReady(true)))
    }

    @Test fun pauseAndResume() {
        val paused = run(Idle, Play, FirstFrame, Pause)
        assertEquals(Showing(false, false), paused)
        assertFalse(paused.showsPause)
        assertEquals(Showing(true, false), reduce(paused, Play))
        assertEquals(Idle, reduce(Idle, Pause))
    }

    @Test fun endedShowsPlayAndReplayGoesFromStart() {
        val ended = run(Idle, Play, FirstFrame, Ended)
        assertEquals(Showing(true, ended = true), ended)
        assertFalse(ended.showsPause)
        assertFalse(ended.coverVisible) // 마지막 프레임이 그대로 보인다
        val replay = reduce(ended, Play)
        assertEquals(Showing(true, ended = false), replay)
        assertTrue(replay.showsPause)
    }

    @Test fun endedBeforeAnyFrameFallsBackToIdle() {
        assertEquals(Idle, run(Idle, Play, Ended))
        assertEquals(Idle, reduce(Idle, Ended))
    }

    @Test fun errorFromActiveFails() {
        assertEquals(Failed, run(Idle, Play, Error))
        assertEquals(Failed, run(Idle, Play, FirstFrame, Error))
        assertEquals(Idle, reduce(Idle, Error))
        assertTrue(Failed.coverVisible)
        assertFalse(Failed.isActive)
        assertEquals(Failed, reduce(Failed, Play))
        assertEquals(Idle, reduce(Failed, Leave)) // 다시 오면 처음 모습
    }

    @Test fun stopCoversAndPausesThenNewFrameUncovers() {
        val covered = run(Idle, Play, FirstFrame, Cover)
        assertEquals(Preparing(false), covered)
        assertTrue(covered.coverVisible)
        assertTrue(covered.isActive) // 플레이어·위치는 그대로
        assertEquals(Showing(false, false), reduce(covered, FirstFrame))
        assertEquals(Idle, reduce(Idle, Cover))
        assertEquals(Failed, reduce(Failed, Cover))
    }

    @Test fun surfaceLossCoversKeepingIntent() {
        assertEquals(Preparing(true), run(Idle, Play, FirstFrame, SurfaceLost))
        assertEquals(Preparing(false), run(Idle, Play, FirstFrame, Pause, SurfaceLost))
        assertEquals(Preparing(false), run(Idle, Play, FirstFrame, Ended, SurfaceLost))
        assertEquals(Preparing(true), reduce(Preparing(true), SurfaceLost))
        assertEquals(Idle, reduce(Idle, SurfaceLost))
    }

    @Test fun leaveAlwaysReturnsToIdle() {
        listOf(Idle, Preparing(true), Showing(true, false), Showing(false, true), Failed).forEach {
            assertEquals(Idle, reduce(it, Leave))
        }
    }

    @Test fun rotationRestoreResumesUnderCover() {
        fun roundTrip(s: VideoUi) = VideoRestore.restore(VideoRestore.save(s))
        assertEquals(Idle, roundTrip(Idle))
        assertEquals(Idle, roundTrip(Failed))
        assertEquals(Idle, roundTrip(Showing(true, ended = true)))
        assertEquals(Preparing(true), roundTrip(Showing(true, ended = false)))
        assertEquals(Preparing(false), roundTrip(Showing(false, ended = false)))
        assertEquals(Preparing(true), roundTrip(Preparing(true)))
        assertEquals(Preparing(false), roundTrip(Preparing(false)))
        assertEquals(Idle, VideoRestore.restore(99))
        // 되살린 뒤 새 첫 프레임이 와야 가림막이 걷힌다.
        assertTrue(roundTrip(Showing(true, false)).coverVisible)
    }
}

class VideoAspectTest {
    @Test fun itemAspectIsThePrior() {
        assertEquals(16f / 9f, VideoAspect.of(1920, 1080)!!, 1e-4f)
        assertEquals(9f / 16f, VideoAspect.of(1080, 1920)!!, 1e-4f)
        assertNull(VideoAspect.of(0, 0))
        assertNull(VideoAspect.of(1920, -1))
    }

    @Test fun formatRotationSwaps() {
        assertEquals(9f / 16f, VideoAspect.of(1920, 1080, 1f, 90)!!, 1e-4f)
        assertEquals(9f / 16f, VideoAspect.of(1920, 1080, 1f, 270)!!, 1e-4f)
        assertEquals(16f / 9f, VideoAspect.of(1920, 1080, 1f, 180)!!, 1e-4f)
        assertEquals(9f / 16f, VideoAspect.of(1920, 1080, 1f, -90)!!, 1e-4f)
    }

    @Test fun nonSquarePixels() {
        // HDV 1440×1080, 픽셀 비율 4:3 → 16:9.
        assertEquals(16f / 9f, VideoAspect.of(1440, 1080, 4f / 3f)!!, 1e-4f)
        // 회전과 함께: 세로 9:16.
        assertEquals(9f / 16f, VideoAspect.of(1440, 1080, 4f / 3f, 90)!!, 1e-4f)
        // 잘못된 픽셀 비율은 1.
        assertEquals(720f / 576f, VideoAspect.of(720, 576, 0f)!!, 1e-4f)
        assertEquals(720f / 576f, VideoAspect.of(720, 576, Float.NaN)!!, 1e-4f)
    }

    @Test fun playerInfoOnlyCorrectsThePrior() {
        val prior = VideoAspect.of(1920, 1080)
        assertEquals(prior, VideoAspect.resolve(prior, null, null))
        // 목록 크기가 회전 전 값이었다면 Format(회전 포함)이 첫 프레임 전에 고친다.
        val format = VideoAspect.of(1920, 1080, 1f, 90)
        assertEquals(format, VideoAspect.resolve(prior, format, null))
        // 디코딩 크기가 가장 믿을 만하다.
        val decoded = VideoAspect.of(1080, 1920)
        assertEquals(decoded, VideoAspect.resolve(prior, format, decoded))
        assertEquals(decoded, VideoAspect.resolve(null, null, decoded))
        // 아무것도 모르면 틀이 없다(미리 보기만).
        assertNull(VideoAspect.resolve(null, null, null))
    }
}
