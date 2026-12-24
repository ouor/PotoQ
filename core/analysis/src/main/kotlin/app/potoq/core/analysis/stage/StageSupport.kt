package app.potoq.core.analysis.stage

import app.potoq.core.analysis.api.PerformanceProfile
import app.potoq.core.analysis.api.StageOutcome
import app.potoq.core.ml.runtime.HtpPerfMode
import app.potoq.core.ml.runtime.OrtNativeException
import kotlin.coroutines.cancellation.CancellationException

/** 분석 속도 등급 → NPU 성능 모드(ARCHITECTURE 2.1 RunOptions). */
internal fun PerformanceProfile.perfMode(): HtpPerfMode = when (this) {
    PerformanceProfile.BACKGROUND_SLOW -> HtpPerfMode.POWER_SAVER
    PerformanceProfile.CHARGING -> HtpPerfMode.HIGH_PERFORMANCE
}

/** 단계 본문을 감싸 예외를 [StageOutcome.Failed] 로 바꾼다(취소는 그대로 던진다). ORT 오류는 일시 오류로 본다. */
internal suspend fun stageCatching(block: suspend () -> StageOutcome): StageOutcome = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: OrtNativeException) {
    StageOutcome.Failed(retryable = true, detail = "ORT_${e.code}")
} catch (e: OutOfMemoryError) {
    StageOutcome.Failed(retryable = true, detail = "OOM")
} catch (e: Exception) {
    StageOutcome.Failed(retryable = false, detail = e::class.simpleName ?: "ERROR")
}
