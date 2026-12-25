package app.potoq.core.analysis.engine

import app.potoq.core.analysis.api.AnalysisStage
import app.potoq.core.analysis.api.PendingMedia
import app.potoq.core.analysis.api.PerformanceProfile
import app.potoq.core.analysis.api.StageId
import app.potoq.core.analysis.api.StageInput
import app.potoq.core.analysis.api.StageOutcome
import app.potoq.core.analysis.api.StageReadiness
import app.potoq.core.media.boundary.DecodeRequest
import app.potoq.core.media.boundary.MediaDecoder
import app.potoq.core.model.ComputeBackend
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.model.MediaSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/** ml 리뷰 M1(의존 단계 미준비·빈 배치)과 M2(반복 실패·세션 오류) 엔진 동작. */
class AnalysisEngineBatchTest {
    private class Ledger(var items: List<LedgerItem>) : AnalysisLedger {
        val asked = mutableListOf<Map<StageId, Int>>()
        val committed = mutableListOf<StageRecord>()
        override suspend fun nextBatch(versions: Map<StageId, Int>, recentFromSortKey: Long, priorityIds: Collection<Long>, limit: Int): List<LedgerItem> {
            asked += versions
            return items
        }
        val events = mutableListOf<String>()
        override suspend fun commit(records: List<StageRecord>) {
            events += "commit"
            committed += records
        }
        override suspend fun reset(mediaIds: Collection<Long>) = Unit
        override fun coverage(embedVersion: Int): Flow<LedgerCoverage> = emptyFlow()
    }

    private class Stage(
        override val id: StageId,
        override val dependsOn: Set<StageId> = emptySet(),
        val ready: Boolean = true,
        val outcome: () -> StageOutcome = { StageOutcome.Done(ComputeBackend.CPU) },
    ) : AnalysisStage {
        var closes = 0
        var events: MutableList<String>? = null
        var failFlush = false
        override suspend fun endBatch() {
            events?.add("endBatch $id")
            if (failFlush) error("flush failed")
        }
        override val version = 7
        override val order = id.ordinal
        override fun decodeNeeds(media: PendingMedia): DecodeRequest? = null
        override suspend fun open(profile: PerformanceProfile) =
            if (ready) StageReadiness.Ready(ComputeBackend.CPU) else StageReadiness.Unavailable("test")
        override suspend fun process(input: StageInput): StageOutcome = outcome()
        override suspend fun forget(mediaIds: List<Long>) = Unit
        override suspend fun close() {
            closes++
        }
    }

    private val decoder = Proxy.newProxyInstance(MediaDecoder::class.java.classLoader, arrayOf(MediaDecoder::class.java)) { _, m, _ ->
        error("unexpected ${m.name}")
    } as MediaDecoder

    private fun item(id: Long, done: Map<StageId, Int> = emptyMap()) = LedgerItem(
        PendingMedia(MediaRef(id, MediaKind.IMAGE), id, 20260101, "image/jpeg", 10, 10, 100, MediaSource.CAMERA, false, null),
        done,
        0,
    )

    private fun engine(ledger: Ledger, vararg stages: AnalysisStage) = AnalysisEngine(stages.toSet(), emptySet(), ledger, decoder)

    private suspend fun AnalysisEngine.batch() = runBatch(PerformanceProfile.values().first(), 0L)

    @Test
    fun stageWithUnreadyDependencyIsLeftOutOfTheQueueQuery() = runBlocking<Unit> {
        val ledger = Ledger(listOf(item(1)))
        val e = engine(ledger, Stage(StageId.EMBED), Stage(StageId.QUALITY, ready = false), Stage(StageId.OCR, dependsOn = setOf(StageId.QUALITY)))
        e.batch()
        assertEquals(mapOf(StageId.EMBED to 7), ledger.asked.single())
    }

    @Test
    fun batchThatRecordsNothingEndsTheRun() = runBlocking<Unit> {
        // 이미 현재 버전(7)인데 큐에 나온 사진: 할 단계가 없다 → 같은 사진을 끝없이 다시 뽑지 않는다.
        val ledger = Ledger(listOf(item(1, mapOf(StageId.EMBED to 7))))
        val r = engine(ledger, Stage(StageId.EMBED)).batch()
        assertTrue(r.exhausted)
        assertFalse(r.backoff)
    }

    @Test
    fun differentStoredVersionIsRedone() = runBlocking<Unit> {
        // 합성 버전(r5): 크기 비교가 아니라 같음 비교. 예전 값(1)도 새 값(7)과 다르면 다시 한다.
        val ledger = Ledger(listOf(item(1, mapOf(StageId.EMBED to 9))))
        engine(ledger, Stage(StageId.EMBED)).batch()
        assertEquals(1, ledger.committed.size)
    }

    @Test
    fun retryableFailuresBackOffThenBecomeARecordedFailure() = runBlocking<Unit> {
        val ledger = Ledger(listOf(item(1)))
        val e = engine(ledger, Stage(StageId.EMBED) { StageOutcome.Failed(true, "OOM") })
        repeat(AnalysisEngine.RETRY_LIMIT - 1) {
            val r = e.batch()
            assertTrue(r.backoff)
            assertFalse(r.exhausted)
        }
        val last = e.batch()
        assertFalse(last.backoff)
        val rec = ledger.committed.single()
        assertEquals(RecordResult.Failed("RETRY_LIMIT_STAGE_EMBED"), rec.result)
    }

    @Test
    fun sessionErrorClosesTheStageSoItReopens() = runBlocking<Unit> {
        val embed = Stage(StageId.EMBED) { StageOutcome.Failed(true, "ORT_6") }
        val oom = Stage(StageId.QUALITY) { StageOutcome.Failed(true, "OOM") }
        engine(Ledger(listOf(item(1))), embed, oom).batch()
        assertEquals(1, embed.closes)
        assertEquals(0, oom.closes)
    }

    @Test
    fun endBatchRunsBeforeTheLedgerCommit() = runBlocking<Unit> {
        val ledger = Ledger(listOf(item(1)))
        val st = Stage(StageId.EMBED).apply { events = ledger.events }
        engine(ledger, st).batch()
        assertEquals(listOf("endBatch EMBED", "commit"), ledger.events)
    }

    @Test
    fun failedEndBatchLeavesTheBatchUnrecorded() = runBlocking<Unit> {
        val ledger = Ledger(listOf(item(1)))
        val st = Stage(StageId.EMBED).apply { events = ledger.events; failFlush = true }
        val r = engine(ledger, st).batch()
        assertEquals(listOf("endBatch EMBED"), ledger.events)
        assertTrue(ledger.committed.isEmpty())
        assertTrue(r.backoff)
    }

    @Test
    fun stoppedBatchStillFlushesBeforePartialCommit() = runBlocking<Unit> {
        val ledger = Ledger(listOf(item(1), item(2)))
        val st = Stage(StageId.EMBED).apply { events = ledger.events }
        var n = 0
        val r = engine(ledger, st).runBatch(PerformanceProfile.values().first(), 0L, beforeItem = { n++ < 1 })
        assertTrue(r.stopped)
        assertEquals(listOf("endBatch EMBED", "commit"), ledger.events)
        assertEquals(1, ledger.committed.size)
    }
}
