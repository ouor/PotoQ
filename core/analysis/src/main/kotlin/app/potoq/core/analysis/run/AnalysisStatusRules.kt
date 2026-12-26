package app.potoq.core.analysis.run

import app.potoq.core.analysis.api.StageId
import app.potoq.core.analysis.engine.LedgerProgress
import app.potoq.core.analysis.policy.DeviceSnapshot
import app.potoq.core.analysis.policy.RunPolicy
import app.potoq.core.analysis.policy.Runner
import app.potoq.core.media.boundary.SyncPhase
import app.potoq.core.model.AnalysisPolicy
import app.potoq.core.model.AnalysisState
import app.potoq.core.model.AnalysisStatus
import app.potoq.core.model.AnalysisStep
import app.potoq.core.model.ComputeBackend
import app.potoq.core.model.PauseReason

/**
 * 장부 진행 + 실행기 상태 → 도메인 [AnalysisStatus](순수 함수, 단위 시험 대상).
 *
 * - 큐가 비었거나([LedgerProgress.pending] = 0) 실행기가 다 돌았으면 IDLE. 할 일이 없는데 RUNNING 으로 남지 않는다(0.9.0, 99% 멈춤).
 * - 단계: 순서대로(EMBED → QUALITY → OCR → CLASSIFY) 처음으로 덜 끝난 단계. 의미 분석이 끝났으면 다음 단계와 그 수를 보인다.
 */
internal object AnalysisStatusRules {
    private val ORDER = listOf(StageId.EMBED, StageId.QUALITY, StageId.OCR, StageId.CLASSIFY)

    fun toStatus(
        policy: AnalysisPolicy,
        device: DeviceSnapshot,
        modelReady: Boolean,
        phase: SyncPhase,
        progress: LedgerProgress,
        running: Boolean,
        exhausted: Boolean,
        backend: ComputeBackend?,
        etaMs: Long?,
        justCompleted: Boolean,
    ): AnalysisStatus {
        val inApp = RunPolicy.decide(device, policy, Runner.IN_APP)
        val (state, reason) = when {
            !modelReady -> AnalysisState.PAUSED to PauseReason.MODEL_NOT_READY
            phase == SyncPhase.NEVER -> AnalysisState.PAUSED to PauseReason.NO_PERMISSION
            running -> AnalysisState.RUNNING to null
            progress.pending == 0 || exhausted -> AnalysisState.IDLE to null
            !inApp.canRun -> AnalysisState.PAUSED to inApp.pauseReason
            // 첫 동기화 중이거나 곧 다음 배치: 실행 중으로 본다.
            else -> AnalysisState.RUNNING to null
        }
        val stage = if (state == AnalysisState.IDLE) null else ORDER.firstOrNull { progress.doneOf(it) < progress.total } ?: StageId.EMBED
        val embedDone = progress.doneOf(StageId.EMBED).coerceAtMost(progress.total)
        return AnalysisStatus(
            state = state,
            analyzed = embedDone,
            total = progress.total,
            step = stage?.step,
            pauseReason = reason,
            backend = backend ?: ComputeBackend.NPU,
            charging = device.charging,
            etaMs = if (state == AnalysisState.RUNNING) etaMs else null,
            policy = policy,
            justCompleted = justCompleted && state == AnalysisState.IDLE,
            stepDone = stage?.let { progress.doneOf(it).coerceAtMost(progress.total) } ?: embedDone,
            failed = progress.failed,
        )
    }
}
