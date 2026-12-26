package app.potoq.core.analysis.run

import app.potoq.core.analysis.api.StageId
import app.potoq.core.analysis.engine.LedgerProgress
import app.potoq.core.analysis.policy.DeviceSnapshot
import app.potoq.core.media.boundary.SyncPhase
import app.potoq.core.model.AnalysisPolicy
import app.potoq.core.model.AnalysisState
import app.potoq.core.model.AnalysisStep
import app.potoq.core.model.PauseReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.9.0 "99% 에서 멈춤": 할 일이 없으면 IDLE, 실패는 끝난 것으로, 의미 분석 뒤 단계는 그 단계와 수로. */
class AnalysisStatusRulesTest {
    private val visibleCool = DeviceSnapshot(0, 0.3f, 80, 300, charging = true, appVisible = true)
    private val hiddenUnplugged = DeviceSnapshot(0, 0.3f, 80, 300, charging = false, appVisible = false)

    private fun progress(total: Int, embed: Int, quality: Int = embed, ocr: Int = embed, classify: Int = embed, failed: Int = 0, pending: Int) =
        LedgerProgress(total, failed, mapOf(StageId.EMBED to embed, StageId.QUALITY to quality, StageId.OCR to ocr, StageId.CLASSIFY to classify), pending)

    private fun status(
        p: LedgerProgress,
        running: Boolean = false,
        exhausted: Boolean = false,
        device: DeviceSnapshot = visibleCool,
        policy: AnalysisPolicy = AnalysisPolicy.WHEN_CHARGING,
        modelReady: Boolean = true,
        phase: SyncPhase = SyncPhase.READY,
        justCompleted: Boolean = false,
    ) = AnalysisStatusRules.toStatus(policy, device, modelReady, phase, p, running, exhausted, null, 60_000L, justCompleted)

    @Test
    fun failuresCountAsFinishedAndEmptyQueueIsIdle() {
        // 5,000 장 중 3 장이 세 번 실패: 남은 일 없음 → 100%, IDLE, 실패 수는 따로.
        val s = status(progress(total = 5000, embed = 5000, failed = 3, pending = 0))
        assertEquals(AnalysisState.IDLE, s.state)
        assertEquals(1f, s.fraction)
        assertEquals(3, s.failed)
        assertNull(s.step)
        assertNull(s.etaMs)
    }

    @Test
    fun exhaustedRunnerIsIdleEvenIfLedgerSaysMore() {
        // 단계가 준비 안 돼 실행기가 다 돌았다고 했으면 "분석 중" 으로 남지 않는다.
        val s = status(progress(total = 100, embed = 99, pending = 1), exhausted = true)
        assertEquals(AnalysisState.IDLE, s.state)
    }

    @Test
    fun pendingWorkWithoutRunnerIsRunningWhenAllowed() {
        val s = status(progress(total = 100, embed = 40, pending = 60))
        assertEquals(AnalysisState.RUNNING, s.state)
        assertEquals(AnalysisStep.EMBED, s.step)
        assertEquals(40, s.analyzed)
        assertEquals(40, s.stepDone)
        assertFalse(s.isLaterStep)
        assertEquals(60_000L, s.etaMs)
    }

    @Test
    fun laterStageIsReportedWithItsOwnCounts() {
        // 의미 분석은 끝났고 글자 인식이 남았다: 단계 = OCR, 1,240 / 5,000.
        val s = status(progress(total = 5000, embed = 5000, quality = 5000, ocr = 1240, classify = 1000, pending = 3760), running = true)
        assertEquals(AnalysisState.RUNNING, s.state)
        assertEquals(AnalysisStep.OCR, s.step)
        assertEquals(5000, s.analyzed)
        assertEquals(1240, s.stepDone)
        assertTrue(s.isLaterStep)
        assertEquals(1240f / 5000, s.stepFraction, 1e-6f)

        val q = status(progress(total = 10, embed = 10, quality = 4, ocr = 2, classify = 2, pending = 6), running = true)
        assertEquals(AnalysisStep.QUALITY, q.step)
        val c = status(progress(total = 10, embed = 10, quality = 10, ocr = 10, classify = 7, pending = 3), running = true)
        assertEquals(AnalysisStep.CLASSIFY, c.step)
        assertEquals(7, c.stepDone)
    }

    @Test
    fun pauseReasonsAreKept() {
        val p = progress(total = 100, embed = 50, pending = 50)
        val user = status(p, policy = AnalysisPolicy.PAUSED)
        assertEquals(AnalysisState.PAUSED, user.state)
        assertEquals(PauseReason.USER, user.pauseReason)
        val charger = status(p, device = hiddenUnplugged)
        assertEquals(PauseReason.WAITING_FOR_CHARGER, charger.pauseReason)
        assertEquals(PauseReason.MODEL_NOT_READY, status(p, modelReady = false).pauseReason)
        assertEquals(PauseReason.NO_PERMISSION, status(p, phase = SyncPhase.NEVER).pauseReason)
        // 쉬는 중에도 남은 단계가 보인다(배너 진행 막대).
        assertEquals(AnalysisStep.EMBED, user.step)
    }

    @Test
    fun runningWinsOverEmptyQueueAndCompletionShowsOnlyWhenIdle() {
        val done = progress(total = 10, embed = 10, pending = 0)
        assertEquals(AnalysisState.RUNNING, status(done, running = true).state)
        assertFalse(status(done, running = true, justCompleted = true).justCompleted)
        assertTrue(status(done, justCompleted = true).justCompleted)
    }

    @Test
    fun noPhotosIsIdle() {
        assertEquals(AnalysisState.IDLE, status(LedgerProgress.EMPTY).state)
    }
}
