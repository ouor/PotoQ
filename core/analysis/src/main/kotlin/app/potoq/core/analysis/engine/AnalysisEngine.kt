package app.potoq.core.analysis.engine

import app.potoq.core.analysis.api.AnalysisStage
import app.potoq.core.analysis.api.PerformanceProfile
import app.potoq.core.analysis.api.PostBatchStage
import app.potoq.core.analysis.api.StageId
import app.potoq.core.analysis.api.StageInput
import app.potoq.core.analysis.api.StageOutcome
import app.potoq.core.analysis.api.StageReadiness
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.media.boundary.DecodeRequest
import app.potoq.core.media.boundary.DecodeResult
import app.potoq.core.media.boundary.MediaDecoder
import app.potoq.core.model.ComputeBackend
import app.potoq.core.model.MediaKind
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import javax.inject.Inject

/** 배치 하나의 결과. [exhausted] = 돌릴 것이 없었다(큐가 비었거나 모든 단계가 준비 안 됨). */
data class BatchResult(
    val processed: Int,
    val exhausted: Boolean,
    val stopped: Boolean = false,
    val modelReady: Boolean,
    val backend: ComputeBackend?,
    val changedDayKeys: Set<Int>,
)

/**
 * 분석 엔진(ARCHITECTURE 2.7). 배치 하나 = 조회(장부) → 사진마다 디코딩 1회(필요한 출력 합침) → 단계 순서대로 →
 * 한 트랜잭션으로 기록 → 후처리. 디코딩은 최대 [DECODE_PARALLELISM] 개 동시에, 단계(NPU)는 한 줄로 돈다(채널 버퍼 8).
 *
 * 엔진은 정책(발열·속도)을 모른다: 실행기가 [beforeItem] 으로 속도 제한 대기를 하고, false 를 돌려 멈추게 한다.
 */
class AnalysisEngine @Inject constructor(
    private val stages: Set<@JvmSuppressWildcards AnalysisStage>,
    private val postStages: Set<@JvmSuppressWildcards PostBatchStage>,
    private val ledger: AnalysisLedger,
    private val decoder: MediaDecoder,
) {
    private val ordered = stages.sortedBy { it.order }

    val embedVersion: Int get() = stages.firstOrNull { it.id == StageId.EMBED }?.version ?: 0

    val ocrVersion: Int get() = stages.firstOrNull { it.id == StageId.OCR }?.version ?: 0

    suspend fun runBatch(
        profile: PerformanceProfile,
        recentFromSortKey: Long,
        priorityIds: Collection<Long> = emptyList(),
        batchSize: Int = BATCH_SIZE,
        beforeItem: suspend () -> Boolean = { true },
    ): BatchResult = coroutineScope {
        val ready = LinkedHashMap<AnalysisStage, ComputeBackend>()
        for (stage in ordered) {
            when (val r = stage.open(profile)) {
                is StageReadiness.Ready -> ready[stage] = r.backend
                is StageReadiness.Unavailable -> PotoqLog.i(TAG) { "stage ${stage.id} unavailable: ${r.detail}" }
            }
        }
        val modelReady = ready.keys.any { it.id == StageId.EMBED } || stages.none { it.id == StageId.EMBED }
        if (ready.isEmpty()) return@coroutineScope BatchResult(0, exhausted = true, modelReady = modelReady, backend = null, changedDayKeys = emptySet())

        val versions = ready.keys.associate { it.id to it.version }
        val items = ledger.nextBatch(versions, recentFromSortKey, priorityIds, batchSize)
        if (items.isEmpty()) return@coroutineScope BatchResult(0, exhausted = true, modelReady = modelReady, backend = ready.values.firstOrNull(), changedDayKeys = emptySet())

        // 디코딩(병렬) → 단계(직렬) 파이프라인.
        val decoded = Channel<Pair<LedgerItem, Decoded>>(capacity = CHANNEL_BUFFER)
        val permits = Semaphore(DECODE_PARALLELISM)
        val producer = launch {
            coroutineScope {
                for (item in items) {
                    val plan = plan(item, ready.keys)
                    permits.acquire()
                    launch {
                        try {
                            decoded.send(item to decode(item, plan))
                        } finally {
                            permits.release()
                        }
                    }
                }
            }
            decoded.close()
        }

        val records = ArrayList<StageRecord>()
        val changedDays = HashSet<Int>()
        var processed = 0
        var lastBackend: ComputeBackend? = null
        var stopped = false
        for ((item, input) in decoded) {
            if (stopped) {
                input.close()
                continue
            }
            if (!beforeItem()) {
                // 멈춤 요청: 끝난 사진까지만 기록한다(2.7, 1 s 이내 정지).
                stopped = true
                input.close()
                producer.cancel()
                continue
            }
            input.use { d ->
                val plan = plan(item, ready.keys)
                if (d.failure != null) {
                    if (!d.failure.retryable) plan.forEach { records += StageRecord(item.media.ref.id, it.id, it.version, RecordResult.Failed(d.failure.code)) }
                    return@use
                }
                val doneNow = item.done.toMutableMap()
                for (stage in plan) {
                    if (!stage.dependsOn.all { dep -> (doneNow[dep] ?: 0) >= (versions[dep] ?: Int.MAX_VALUE) }) continue
                    val outcome = runCatching { stage.process(StageInput(item.media, d.image, d.frames)) }
                        .getOrElse { e -> if (e is kotlinx.coroutines.CancellationException) throw e else StageOutcome.Failed(true, e.toString()) }
                    when (outcome) {
                        is StageOutcome.Done -> {
                            records += StageRecord(item.media.ref.id, stage.id, stage.version, RecordResult.Done(outcome.backend))
                            doneNow[stage.id] = stage.version
                            lastBackend = outcome.backend
                            changedDays += item.media.dayKey
                        }
                        StageOutcome.NotApplicable -> {
                            records += StageRecord(item.media.ref.id, stage.id, stage.version, RecordResult.NotApplicable)
                            doneNow[stage.id] = stage.version
                        }
                        is StageOutcome.Failed -> if (!outcome.retryable) {
                            PotoqLog.w(TAG) { "stage ${stage.id} failed: ${outcome.detail}" }
                            records += StageRecord(item.media.ref.id, stage.id, stage.version, RecordResult.Failed("STAGE_${stage.id}"))
                        }
                    }
                }
                processed++
            }
        }
        ledger.commit(records)
        if (changedDays.isNotEmpty()) postStages.forEach { runCatching { it.afterBatch(changedDays) }.onFailure { e -> PotoqLog.w(TAG, e) { "post ${it.name}" } } }
        BatchResult(processed, exhausted = false, stopped = stopped, modelReady = modelReady, backend = lastBackend ?: ready.values.firstOrNull(), changedDayKeys = changedDays)
    }

    /** 사진이 지워지거나 바뀜: 단계 결과를 버리고(단계별 forget) 바뀐 것은 장부를 초기화. */
    suspend fun forget(removed: List<Long>, modified: List<Long>) {
        val all = removed + modified
        if (all.isEmpty()) return
        stages.forEach { it.forget(all) }
        if (modified.isNotEmpty()) ledger.reset(modified)
    }

    suspend fun closeStages() = stages.forEach { it.close() }

    private fun plan(item: LedgerItem, ready: Collection<AnalysisStage>): List<AnalysisStage> =
        ordered.filter { it in ready && (item.done[it.id] ?: 0) < it.version }

    private class Failure(val retryable: Boolean, val code: String)

    private class Decoded(
        val image: app.potoq.core.media.boundary.DecodedImage?,
        val frames: List<app.potoq.core.media.boundary.VideoFrame>,
        val failure: Failure?,
    ) : AutoCloseable {
        override fun close() {
            image?.close()
            frames.forEach { it.close() }
        }
    }

    private suspend fun decode(item: LedgerItem, plan: List<AnalysisStage>): Decoded {
        val needs = plan.mapNotNull { it.decodeNeeds(item.media) }
        if (needs.isEmpty()) return Decoded(null, emptyList(), null)
        val request = DecodeRequest(
            embed = needs.any { it.embed },
            detailMaxSide = needs.mapNotNull { it.detailMaxSide }.maxOrNull(),
        )
        return if (item.media.ref.kind == MediaKind.VIDEO) {
            when (val r = decoder.decodeVideoFrames(item.media.ref, request)) {
                is DecodeResult.Ok -> Decoded(null, r.value, null)
                is DecodeResult.Failed -> Decoded(null, emptyList(), Failure(r.retryable, "DECODE_${r.reason}"))
            }
        } else {
            when (val r = decoder.decode(item.media.ref, request)) {
                is DecodeResult.Ok -> Decoded(r.value, emptyList(), null)
                is DecodeResult.Failed -> Decoded(null, emptyList(), Failure(r.retryable, "DECODE_${r.reason}"))
            }
        }
    }

    companion object {
        const val BATCH_SIZE = 32
        const val DECODE_PARALLELISM = 4
        const val CHANNEL_BUFFER = 8
        private const val TAG = "Analysis"
    }
}
