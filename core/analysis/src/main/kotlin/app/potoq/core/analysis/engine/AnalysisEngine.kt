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
    /** 배치의 모든 사진이 다시 시도할 수 있는 실패였다: 실행기는 잠시 쉬고 다시 돈다(ml 리뷰 M2). */
    val backoff: Boolean = false,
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

    /** 단계별 현재 버전(진행률 계산용). 등록되지 않은 단계는 빠진다. */
    fun versions(): Map<StageId, Int> = ordered.associate { it.id to it.version }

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
        closeOverDependencies(ready)
        val modelReady = ready.keys.any { it.id == StageId.EMBED } || stages.none { it.id == StageId.EMBED }
        if (ready.isEmpty()) return@coroutineScope BatchResult(0, exhausted = true, modelReady = modelReady, backend = null, changedDayKeys = emptySet())

        val versions = ready.keys.associate { it.id to it.version }
        val items = ledger.nextBatch(versions, recentFromSortKey, priorityIds, batchSize)
        if (items.isEmpty()) return@coroutineScope BatchResult(0, exhausted = true, modelReady = modelReady, backend = ready.values.firstOrNull(), changedDayKeys = emptySet())

        // 디코딩(병렬) → 단계(직렬) 파이프라인.
        val decoded = Channel<Pair<LedgerItem, Decoded>>(capacity = CHANNEL_BUFFER)
        val permits = Semaphore(DECODE_PARALLELISM)
        val producer = launch {
            try {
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
            } finally {
                // 멈춤(producer.cancel)에서도 닫아야 아래 소비 루프가 끝난다.
                decoded.close()
            }
        }

        val records = ArrayList<StageRecord>()
        var retryableOnly = 0
        val sessionErrors = LinkedHashSet<AnalysisStage>()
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
                    val code = if (d.failure.retryable) retryLimitCode(item.media.ref.id, DECODE_KEY, d.failure.code) else d.failure.code
                    if (code == null) retryableOnly++ else plan.forEach { records += StageRecord(item.media.ref.id, it.id, it.version, RecordResult.Failed(code)) }
                    return@use
                }
                clearRetries(item.media.ref.id, DECODE_KEY)
                var retriedHere = false
                val doneNow = item.done.toMutableMap()
                for (stage in plan) {
                    if (!stage.dependsOn.all { dep -> (doneNow[dep] ?: 0) == versions[dep] }) continue
                    val outcome = runCatching { stage.process(StageInput(item.media, d.image, d.frames)) }
                        .getOrElse { e -> if (e is kotlinx.coroutines.CancellationException) throw e else StageOutcome.Failed(true, e.toString()) }
                    when (outcome) {
                        is StageOutcome.Done -> {
                            clearRetries(item.media.ref.id, stage.id.name)
                            records += StageRecord(item.media.ref.id, stage.id, stage.version, RecordResult.Done(outcome.backend))
                            doneNow[stage.id] = stage.version
                            lastBackend = outcome.backend
                            changedDays += item.media.dayKey
                        }
                        StageOutcome.NotApplicable -> {
                            records += StageRecord(item.media.ref.id, stage.id, stage.version, RecordResult.NotApplicable)
                            doneNow[stage.id] = stage.version
                        }
                        is StageOutcome.Failed -> {
                            if (outcome.detail.startsWith(SESSION_ERROR_PREFIX)) sessionErrors += stage
                            val code = if (outcome.retryable) retryLimitCode(item.media.ref.id, stage.id.name, "STAGE_${stage.id}") else "STAGE_${stage.id}"
                            if (code == null) {
                                retriedHere = true
                            } else {
                                PotoqLog.w(TAG) { "stage ${stage.id} failed: ${outcome.detail}" }
                                records += StageRecord(item.media.ref.id, stage.id, stage.version, RecordResult.Failed(code))
                            }
                        }
                    }
                }
                if (retriedHere) retryableOnly++
                processed++
            }
        }
        // 단계가 모아 둔 결과를 먼저 쓴다. 실패하면 장부에 "끝남" 을 남기지 않는다(데이터 없이 Done 이 되지 않게).
        val flushed = runCatching { ready.keys.forEach { it.endBatch() } }
        if (flushed.isFailure) {
            val e = flushed.exceptionOrNull()
            if (e is kotlinx.coroutines.CancellationException) throw e
            PotoqLog.w(TAG, e) { "endBatch failed, batch not recorded" }
            return@coroutineScope BatchResult(processed, exhausted = false, stopped = stopped, backoff = !stopped, modelReady = modelReady, backend = lastBackend, changedDayKeys = emptySet())
        }
        ledger.commit(records)
        // 세션 오류(ORT_*): 그 단계를 닫는다. 다음 배치의 open() 이 세션을 다시 만들고, NPU 가 안 되면 CPU 로 연다(2.1).
        sessionErrors.forEach { st ->
            PotoqLog.w(TAG) { "stage ${st.id} session error, reopening next batch" }
            runCatching { st.close() }
        }
        if (changedDays.isNotEmpty()) postStages.forEach { runCatching { it.afterBatch(changedDays) }.onFailure { e -> PotoqLog.w(TAG, e) { "post ${it.name}" } } }
        // 아무것도 기록하지 못한 배치(ml 리뷰 M1b): 다시 시도할 실패만 있었다면 쉬었다가, 아니면 끝.
        val backoff = !stopped && records.isEmpty() && retryableOnly > 0
        val exhausted = !stopped && records.isEmpty() && !backoff
        BatchResult(processed, exhausted = exhausted, stopped = stopped, backoff = backoff, modelReady = modelReady, backend = lastBackend ?: ready.values.firstOrNull(), changedDayKeys = changedDays)
    }

    /** 사진이 지워지거나 바뀜: 단계 결과를 버리고(단계별 forget) 바뀐 것은 장부를 초기화. */
    suspend fun forget(removed: List<Long>, modified: List<Long>) {
        val all = removed + modified
        if (all.isEmpty()) return
        stages.forEach { it.forget(all) }
        if (modified.isNotEmpty()) ledger.reset(modified)
    }

    /**
     * 분석 제외 폴더로 옮겨 간 사진: 단계 결과를 버리고(단계별 forget) 그 날짜의 정리 묶음을 다시 만든다.
     * 장부 행은 실행기가 지운다(다시 포함되면 처음부터).
     */
    suspend fun forgetExcluded(mediaIds: List<Long>, dayKeys: Set<Int>) {
        if (mediaIds.isEmpty()) return
        stages.forEach { it.forget(mediaIds) }
        if (dayKeys.isNotEmpty()) postStages.forEach { runCatching { it.afterBatch(dayKeys) }.onFailure { e -> PotoqLog.w(TAG, e) { "post ${it.name}" } } }
    }

    /** (사진, 단계) 별 연속 재시도 수. 프로세스 안에서만 센다(재시작하면 다시 [RETRY_LIMIT] 번). */
    private val retries = HashMap<Pair<Long, String>, Int>()

    private fun clearRetries(mediaId: Long, key: String) = synchronized(retries) { retries.remove(mediaId to key) }

    /** 다시 시도할 실패 한 번 더. [RETRY_LIMIT] 번째면 기록할 실패 코드, 아니면 null(기록하지 않음). */
    private fun retryLimitCode(mediaId: Long, key: String, code: String): String? = synchronized(retries) {
        val n = (retries[mediaId to key] ?: 0) + 1
        if (n >= RETRY_LIMIT) {
            retries.remove(mediaId to key)
            "RETRY_LIMIT_$code"
        } else {
            retries[mediaId to key] = n
            null
        }
    }

    /** 의존 단계가 준비되지 않은 단계를 뺀다(ml 리뷰 M1a). 빼지 않으면 그 단계 때문에 같은 사진이 매 배치 다시 뽑힌다. */
    private fun closeOverDependencies(ready: MutableMap<AnalysisStage, ComputeBackend>) {
        while (true) {
            val readyIds = ready.keys.mapTo(HashSet()) { it.id }
            val blocked = ready.keys.filter { !readyIds.containsAll(it.dependsOn) }
            if (blocked.isEmpty()) return
            blocked.forEach {
                PotoqLog.i(TAG) { "stage ${it.id} skipped: dependency not ready" }
                ready.remove(it)
            }
        }
    }

    suspend fun closeStages() = stages.forEach { it.close() }

    private fun plan(item: LedgerItem, ready: Collection<AnalysisStage>): List<AnalysisStage> =
        ordered.filter { it in ready && (item.done[it.id] ?: 0) != it.version }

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

        /** 같은 사진·단계가 다시 시도할 실패를 이만큼 거듭하면 실패로 기록한다(fail_count +1, 3번이면 큐에서 빠짐). */
        const val RETRY_LIMIT = 5
        private const val DECODE_KEY = "DECODE"

        /** stageCatching 이 ORT 오류에 붙이는 접두어(코어 A). 세션을 다시 만들어야 한다는 뜻. */
        private const val SESSION_ERROR_PREFIX = "ORT_"
        private const val TAG = "Analysis"
    }
}
