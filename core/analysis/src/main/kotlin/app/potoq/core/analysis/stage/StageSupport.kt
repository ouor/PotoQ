package app.potoq.core.analysis.stage

import app.potoq.core.analysis.api.PerformanceProfile
import app.potoq.core.analysis.api.StageOutcome
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.ml.api.HtpPerfMode
import app.potoq.core.ml.runtime.OrtNativeException
import app.potoq.core.model.ComputeBackend
import kotlin.coroutines.cancellation.CancellationException

/** 분석 속도 등급 → NPU 성능 모드(ARCHITECTURE 2.1 RunOptions). */
internal fun PerformanceProfile.perfMode(): HtpPerfMode = when (this) {
    PerformanceProfile.BACKGROUND_SLOW -> HtpPerfMode.POWER_SAVER
    PerformanceProfile.CHARGING -> HtpPerfMode.HIGH_PERFORMANCE
}

/** 단계 본문을 감싸 예외를 [StageOutcome.Failed] 로 바꾼다(취소는 그대로 던진다). ORT 오류는 일시 오류로 본다. */
internal suspend fun stageCatching(meter: StageMeter? = null, block: suspend () -> StageOutcome): StageOutcome {
    val t0 = System.nanoTime()
    val out = catching(block)
    meter?.record(out, System.nanoTime() - t0)
    return out
}

private suspend fun catching(block: suspend () -> StageOutcome): StageOutcome = try {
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

/**
 * 배치 하나의 단계 측정(ARCHITECTURE 13.4 Analysis): 장수·사진당 시간·NPU/CPU·실패 사유. [flush] 는 단계의 endBatch 에서.
 * 사진 경로·파일명은 남기지 않는다(실패 사유 코드만).
 */
internal class StageMeter(private val stage: String) {
    private var n = 0
    private var ns = 0L
    private var maxNs = 0L
    private var skipped = 0
    private val done = HashMap<ComputeBackend, Int>()
    private val failed = HashMap<String, Int>()

    @Synchronized fun record(out: StageOutcome, tookNs: Long) {
        n++
        ns += tookNs
        if (tookNs > maxNs) maxNs = tookNs
        when (out) {
            is StageOutcome.Done -> done.merge(out.backend, 1, Int::plus)
            StageOutcome.NotApplicable -> skipped++
            is StageOutcome.Failed -> {
                failed.merge(out.detail.take(40), 1, Int::plus)
                PotoqLog.d(TAG) { "$stage failed ${out.detail.take(80)} retryable=${out.retryable}" }
            }
        }
    }

    @Synchronized fun flush() {
        if (n == 0) return
        val ms = ns / 1e6
        val line = "$stage batch n=$n done=${done.entries.joinToString(",") { "${it.key}:${it.value}" }.ifEmpty { "0" }} " +
            "skip=$skipped fail=${failed.values.sum()} total=${"%.0f".format(ms)}ms avg=${"%.1f".format(ms / n)}ms max=${"%.0f".format(maxNs / 1e6)}ms" +
            (if (failed.isEmpty()) "" else " reasons=${failed.entries.joinToString(",") { "${it.key}x${it.value}" }}")
        if (failed.isEmpty()) PotoqLog.i(TAG) { line } else PotoqLog.w(TAG) { line }
        n = 0; ns = 0; maxNs = 0; skipped = 0; done.clear(); failed.clear()
    }

    companion object {
        const val TAG = "Analysis"
    }
}
