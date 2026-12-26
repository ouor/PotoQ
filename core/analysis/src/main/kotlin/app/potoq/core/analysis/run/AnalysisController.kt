package app.potoq.core.analysis.run

import app.potoq.core.analysis.api.AnalysisPolicyStore
import app.potoq.core.analysis.engine.AnalysisEngine
import app.potoq.core.analysis.engine.LedgerCoverage
import app.potoq.core.analysis.engine.LedgerProgress
import app.potoq.core.analysis.engine.RoomAnalysisLedger
import app.potoq.core.analysis.policy.DeviceSnapshot
import app.potoq.core.analysis.policy.EtaEstimator
import app.potoq.core.analysis.policy.RateLimiter
import app.potoq.core.analysis.policy.RunDecision
import app.potoq.core.analysis.policy.RunPolicy
import app.potoq.core.analysis.policy.Runner
import app.potoq.core.common.di.ApplicationScope
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.common.modelfiles.ModelFiles
import app.potoq.core.common.time.Clock
import app.potoq.core.media.boundary.MediaChangeEvents
import app.potoq.core.media.boundary.SyncPhase
import app.potoq.core.model.AnalysisPolicy
import app.potoq.core.model.AnalysisStatus
import app.potoq.core.model.ComputeBackend
import app.potoq.core.model.PauseReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 분석 실행기(2.7). 앱 안 실행기(앱이 보일 때·충전 중)와 WorkManager 작업([runInWorker])이 같은 배치 반복을 쓰고,
 * [runLock] 으로 동시에 하나만 돈다. 큐는 장부 조회로 만든다(저장 안 함).
 *
 * - 멈춤: 조건이 바뀌면 다음 사진 전에 멈추고 끝난 사진까지 기록(1 s 이내, [AnalysisEngine.runBatch] beforeItem).
 * - 우선순위: 앱이 보일 때 새로 들어온 사진 → 최근 3개월 → 나머지(최신순).
 * - 진행 상태: 상태·사유가 바뀌면 즉시, 진행 수치는 최대 초당 1번.
 */
@Singleton
class AnalysisController @Inject constructor(
    private val engine: AnalysisEngine,
    private val ledger: RoomAnalysisLedger,
    private val device: DeviceMonitor,
    private val policyStore: AnalysisPolicyStore,
    private val modelFiles: ModelFiles,
    private val media: MediaChangeEvents,
    private val scheduler: AnalysisScheduler,
    private val clock: Clock,
    @ApplicationScope private val scope: CoroutineScope,
) {
    enum class WorkerOutcome { DONE, RETRY_LATER, NOT_RUNNABLE }

    private data class Inputs(
        val policy: AnalysisPolicy,
        val device: DeviceSnapshot,
        val modelReady: Boolean,
        val phase: SyncPhase,
        val wake: Int,
    )

    /** 실행 중 수치(초당 1번 갱신). */
    private data class Runtime(
        val running: Boolean = false,
        val backend: ComputeBackend? = null,
        val etaMs: Long? = null,
        val justCompleted: Boolean = false,
        /** 실행기가 큐를 다 돌았다(더 할 수 있는 것이 없다). 깨울 일(사진 변경·폴더·조건)이 생기면 내린다. */
        val exhausted: Boolean = false,
    )

    private val started = AtomicBoolean(false)
    private val runLock = Mutex()
    private val wake = MutableStateFlow(0)
    private val runtime = MutableStateFlow(Runtime())
    private val priority = LinkedHashSet<Long>()
    private val eta = EtaEstimator()
    private val limiter = RateLimiter { android.os.SystemClock.elapsedRealtime() }
    private var lastRuntimeEmit = 0L

    private val inputs: StateFlow<Inputs> by lazy {
        combine(
            policyStore.policy,
            device.state,
            modelFiles.installed.map { it != null },
            media.phase,
            wake,
        ) { p, d, m, ph, w -> Inputs(p, d, m, ph, w) }
            .stateIn(scope, SharingStarted.Eagerly, Inputs(AnalysisPolicy.WHEN_CHARGING, device.state.value, false, SyncPhase.NEVER, 0))
    }

    private val progress: Flow<LedgerProgress> =
        modelFiles.installed.map { engine.versions() }.distinctUntilChanged().flatMapLatest { ledger.progress(it) }

    /** 기능 준비 판단용: (의미 분석 범위, 글자 인식 범위). */
    val featureCoverage: Flow<Pair<LedgerCoverage, LedgerCoverage>> =
        combine(ledger.coverage(engine.embedVersion), ledger.ocrCoverage(engine.ocrVersion)) { e, o -> e to o }

    /** 모델(분석 파일) 설치 여부. */
    val modelInstalled: Flow<Boolean> = modelFiles.installed.map { it != null }.distinctUntilChanged()

    /** 도메인 진행 상태. 부수 효과 없음(실행기는 앱 시작 때 [start], ARCHITECTURE 12). */
    val status: Flow<AnalysisStatus> =
        combine(inputs, progress, runtime) { i, p, r -> toStatus(i, p, r) }.distinctUntilChanged()

    /** 실행기 시작(여러 번 불러도 한 번). 앱 시작 때 AppInitializer 가 부른다. */
    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch { consumeMediaChanges() }
        scope.launch { runLock.withLock { sweepExcluded() } } // 지난 실행에서 못 지운 제외 폴더 결과
        scope.launch { inAppLoop() }
        scope.launch {
            policyStore.policy.distinctUntilChanged().collect { scheduler.schedule(it) }
        }
    }

    suspend fun setPolicy(policy: AnalysisPolicy) {
        policyStore.set(policy)
        wakeUp()
    }

    /** 장부를 밖에서 바꿨을 때(디버그 reindex) 실행기를 깨운다. */
    fun wakeUp() {
        runtime.update { it.copy(exhausted = false) }
        wake.update { it + 1 }
    }

    /**
     * 분석할 폴더 켜기·끄기(설정 › 분석할 폴더). 바로 저장한다.
     * 끄면 그 폴더 사진의 결과를 지운다(실행 중이면 지금 배치가 끝난 뒤 실행기가, 아니면 바로). 켜면 다시 분석 대상.
     */
    suspend fun setFolderAnalyzed(bucketId: Long, analyzed: Boolean) {
        ledger.setFolderExcluded(bucketId, excluded = !analyzed)
        PotoqLog.i(TAG) { "folder ${if (analyzed) "included" else "excluded"}" }
        wakeUp()
        if (analyzed) {
            inputs.value.policy.takeIf { it != AnalysisPolicy.PAUSED }?.let(scheduler::schedule)
        } else {
            scope.launch { runLock.withLock { sweepExcluded() } }
        }
    }
    fun acknowledgeCompletion() = runtime.update { it.copy(justCompleted = false) }

    /** 분석 결과 지우기(X-04): 장부를 비우고 단계별 결과를 지운 뒤 처음부터. */
    suspend fun clearAll() = runLock.withLock {
        val ids = ledger.clearAll()
        engine.forget(removed = ids, modified = emptyList())
        eta.reset()
        wakeUp()
    }

    /** WorkManager 작업 본문: 돌 수 없거나 다 끝날 때까지. */
    suspend fun runInWorker(): WorkerOutcome {
        start()
        val i = inputs.value
        if (!i.modelReady || i.phase != SyncPhase.READY) return WorkerOutcome.NOT_RUNNABLE
        val first = decide(Runner.WORKER)
        if (!first.canRun) {
            return if (first.pauseReason in RETRYABLE) WorkerOutcome.RETRY_LATER else WorkerOutcome.NOT_RUNNABLE
        }
        val exhausted = runLock.withLock { runBatches(Runner.WORKER) }
        if (exhausted && inputs.value.policy == AnalysisPolicy.ALL_NOW) policyStore.set(AnalysisPolicy.WHEN_CHARGING) // "지금 전부" 는 1회
        return when {
            exhausted -> WorkerOutcome.DONE
            decide(Runner.WORKER).pauseReason in RETRYABLE -> WorkerOutcome.RETRY_LATER
            else -> WorkerOutcome.NOT_RUNNABLE
        }
    }

    private suspend fun inAppLoop() {
        var exhaustedAtWake = -1
        while (true) {
            inputs.first { it.modelReady && it.phase == SyncPhase.READY && it.wake != exhaustedAtWake && decide(Runner.IN_APP, it).canRun }
            val wakeBefore = inputs.value.wake
            val exhausted = runLock.withLock { runBatches(Runner.IN_APP) }
            if (exhausted) exhaustedAtWake = wakeBefore
        }
    }

    /** @return true = 큐가 비었다. */
    private suspend fun runBatches(runner: Runner): Boolean {
        var processedTotal = 0
        var backoffMs = 0L
        try {
            while (true) {
                device.refreshHeadroom()
                val d = decide(runner)
                if (!d.canRun) return false
                setRuntime(force = true) { it.copy(running = true, exhausted = false) }
                val t0 = android.os.SystemClock.elapsedRealtime()
                val result = engine.runBatch(
                    profile = d.profile,
                    recentFromSortKey = clock.nowMs() - RECENT_WINDOW_MS,
                    priorityIds = drainPriority(),
                    beforeItem = {
                        val now = decide(runner)
                        if (!now.canRun) {
                            false
                        } else {
                            val wait = limiter.acquire(now.maxPerSecond)
                            if (wait > 0) delay(wait)
                            true
                        }
                    },
                )
                eta.record(result.processed, android.os.SystemClock.elapsedRealtime() - t0)
                processedTotal += result.processed
                // 배치 도중 제외된 폴더의 사진이 방금 기록됐을 수 있다.
                sweepExcluded()
                val p = ledger.progress(engine.versions()).first()
                setRuntime(force = false) { it.copy(backend = result.backend ?: it.backend, etaMs = eta.etaMs(p.pending)) }
                if (result.exhausted) {
                    setRuntime(force = true) { it.copy(exhausted = true, justCompleted = it.justCompleted || processedTotal > 0) }
                    return true
                }
                if (result.stopped) return false
                if (result.backoff) {
                    // 배치 전체가 다시 시도할 실패(세션 오류 등): 같은 사진을 쉬지 않고 다시 돌지 않는다(ml 리뷰 M2).
                    backoffMs = if (backoffMs == 0L) BACKOFF_FIRST_MS else (backoffMs * 2).coerceAtMost(BACKOFF_MAX_MS)
                    PotoqLog.i(TAG) { "$runner backoff ${backoffMs / 1000}s" }
                    setRuntime(force = true) { it.copy(running = false) }
                    val wakeBefore = inputs.value.wake
                    withTimeoutOrNull(backoffMs) { inputs.first { it.wake != wakeBefore || !decide(runner, it).canRun } }
                } else {
                    backoffMs = 0L
                }
            }
        } finally {
            setRuntime(force = true) { it.copy(running = false) }
            if (processedTotal > 0) PotoqLog.i(TAG) { "$runner processed $processedTotal" }
        }
    }

    private suspend fun consumeMediaChanges() {
        media.changes.collect { change ->
            if (change.isEmpty) return@collect
            engine.forget(change.removed, change.modified)
            if (change.whileVisible) synchronized(priority) { priority += change.added }
            wakeUp()
            inputs.value.policy.takeIf { it != AnalysisPolicy.PAUSED }?.let(scheduler::schedule)
        }
    }

    private fun drainPriority(): List<Long> = synchronized(priority) { priority.toList().also { priority.clear() } }

    private fun decide(runner: Runner, i: Inputs = inputs.value): RunDecision = RunPolicy.decide(i.device, i.policy, runner)

    private fun setRuntime(force: Boolean, transform: (Runtime) -> Runtime) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now - lastRuntimeEmit < 1_000) return
        lastRuntimeEmit = now
        runtime.update(transform)
    }

    /** 제외 폴더에 남은 결과를 지운다(단계 결과 → 장부 행). [runLock] 안에서 부른다. 보통 조회 한 번으로 끝난다. */
    private suspend fun sweepExcluded() {
        try {
            var swept = 0
            while (true) {
                val rows = ledger.excludedWithLedger()
                if (rows.isEmpty()) break
                val ids = rows.map { it.first }
                engine.forgetExcluded(ids, rows.mapTo(HashSet()) { it.second })
                ledger.deleteRows(ids)
                swept += ids.size
            }
            if (swept > 0) PotoqLog.i(TAG) { "excluded folders: forgot $swept" }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            PotoqLog.w(TAG, e) { "excluded sweep failed" }
        }
    }

    private fun toStatus(i: Inputs, p: LedgerProgress, r: Runtime): AnalysisStatus =
        AnalysisStatusRules.toStatus(
            policy = i.policy,
            device = i.device,
            modelReady = i.modelReady,
            phase = i.phase,
            progress = p,
            running = r.running,
            exhausted = r.exhausted,
            backend = r.backend,
            etaMs = r.etaMs,
            justCompleted = r.justCompleted,
        )

    private companion object {
        const val TAG = "Analysis"
        const val RECENT_WINDOW_MS = 90L * 24 * 60 * 60 * 1000
        const val BACKOFF_FIRST_MS = 30_000L
        const val BACKOFF_MAX_MS = 10 * 60_000L
        val RETRYABLE = setOf(PauseReason.THERMAL, PauseReason.BATTERY_HOT)
    }
}
