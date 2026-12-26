package app.potoq.core.analysis

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.potoq.core.analysis.api.StageId
import app.potoq.core.analysis.engine.RecordResult
import app.potoq.core.analysis.engine.RoomAnalysisLedger
import app.potoq.core.analysis.engine.StageRecord
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.PotoqDatabases
import app.potoq.core.database.media.MediaEntity
import app.potoq.core.database.media.MediaTypes
import app.potoq.core.database.media.SourceCodes
import app.potoq.core.model.ComputeBackend
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** 장부 조회(큐 순서·버전·실패·휴지통 제외·범위)를 실제 Room(번들 SQLite)으로 기기에서 확인. 가짜 행만 쓴다. */
@RunWith(AndroidJUnit4::class)
class RoomAnalysisLedgerTest {
    private lateinit var db: PotoqDatabase
    private lateinit var ledger: RoomAnalysisLedger
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L
    private val v = mapOf(StageId.EMBED to 1, StageId.OCR to 1)

    @Before fun setUp() = runBlocking<Unit> {
        db = PotoqDatabases.build(InstrumentationRegistry.getInstrumentation().targetContext, Dispatchers.IO, name = null)
        ledger = RoomAnalysisLedger(db.analysisDao())
        db.mediaDao().upsert(
            listOf(
                media(1, now - 200 * day),
                media(2, now - 10 * day),
                media(3, now - 400 * day),
                media(4, now - 1 * day, trashed = true),
                media(5, now - 5 * day, video = true),
            ),
        )
    }

    @After fun tearDown() = db.close()

    @Test fun queueOrderPriorityRecentThenRest() = runBlocking<Unit> {
        val recentFrom = now - 90 * day
        val ids = ledger.nextBatch(v, recentFrom, priorityIds = listOf(3L), limit = 10).map { it.media.ref.id }
        // 3(우선) → 최근 3개월(5, 2) → 나머지(1)  · 휴지통 4 제외
        assertThat(ids).containsExactly(3L, 5L, 2L, 1L).inOrder()
    }

    @Test fun doneAndFailedLeaveQueue() = runBlocking<Unit> {
        ledger.commit(
            listOf(
                StageRecord(2, StageId.EMBED, 1, RecordResult.Done(ComputeBackend.NPU)),
                StageRecord(2, StageId.OCR, 1, RecordResult.NotApplicable),
            ),
        )
        repeat(3) { ledger.commit(listOf(StageRecord(1, StageId.EMBED, 1, RecordResult.Failed("DECODE_UNSUPPORTED")))) }
        val ids = ledger.nextBatch(v, 0, emptyList(), 10).map { it.media.ref.id }
        assertThat(ids).containsExactly(5L, 3L).inOrder()
        // 0.9.0: 세 번 실패한 1 은 큐에서 빠지고 범위에서는 끝난 것으로 센다(2 + 1).
        assertThat(ledger.coverage(1).first().analyzed).isEqualTo(2)
        assertThat(ledger.coverage(1).first().total).isEqualTo(4)
        assertThat(ledger.ocrCoverage(1).first().analyzed).isEqualTo(2)
        val p = ledger.progress(v).first()
        assertThat(p.total).isEqualTo(4)
        assertThat(p.failed).isEqualTo(1)
        assertThat(p.doneOf(StageId.EMBED)).isEqualTo(2)
        assertThat(p.pending).isEqualTo(2)
    }

    /** 큐가 빌 때까지(실패 포함) 기록하면 진행은 100%, 남은 일 0. */
    @Test fun failuresDoNotBlockCompletion() = runBlocking<Unit> {
        listOf(2L, 3L, 5L).forEach { id ->
            ledger.commit(listOf(StageRecord(id, StageId.EMBED, 1, RecordResult.Done(ComputeBackend.NPU)), StageRecord(id, StageId.OCR, 1, RecordResult.NotApplicable)))
        }
        repeat(3) { ledger.commit(listOf(StageRecord(1, StageId.EMBED, 1, RecordResult.Failed("DECODE_UNSUPPORTED")))) }
        assertThat(ledger.nextBatch(v, 0, emptyList(), 10)).isEmpty()
        val p = ledger.progress(v).first()
        assertThat(p.pending).isEqualTo(0)
        assertThat(p.doneOf(StageId.EMBED)).isEqualTo(p.total)
        assertThat(p.doneOf(StageId.OCR)).isEqualTo(p.total)
        assertThat(p.failed).isEqualTo(1)
        // 등록되지 않은 단계(버전 0)는 끝난 것으로 센다.
        assertThat(p.doneOf(StageId.QUALITY)).isEqualTo(p.total)
    }

    /**
     * 분석 제외 폴더: 큐·범위·진행률에서 빠지지만 장부는 그대로(0.9.2 숨김, 지우지 않음).
     * 다시 켜면 분석했던 사진(10)은 끝난 그대로이고, 한 번도 분석하지 않은 사진(11)만 큐에 든다.
     */
    @Test fun excludedFolderLeavesQueueAndTotals() = runBlocking<Unit> {
        db.mediaDao().upsert(listOf(media(10, now - 2 * day, bucket = 2), media(11, now - 3 * day, bucket = 2)))
        ledger.commit(listOf(StageRecord(10, StageId.EMBED, 1, RecordResult.Done(ComputeBackend.NPU))))
        assertThat(ledger.progress(v).first().total).isEqualTo(6)

        db.albumDao().putFolderAttr(app.potoq.core.database.user.FolderAttrEntity(bucketId = 2, isProtected = true))
        ledger.setFolderExcluded(2, excluded = true)
        assertThat(db.albumDao().folderAttr(2)?.isProtected).isTrue()
        assertThat(db.albumDao().folderAttr(2)?.analysisExcluded).isTrue()
        assertThat(ledger.nextBatch(v, 0, emptyList(), 10).map { it.media.ref.id }).containsNoneOf(10L, 11L)
        assertThat(ledger.coverage(1).first().total).isEqualTo(4)
        assertThat(ledger.ocrCoverage(1).first().total).isEqualTo(4)
        val p = ledger.progress(v).first()
        assertThat(p.total).isEqualTo(4)
        assertThat(p.doneOf(StageId.EMBED)).isEqualTo(0)
        assertThat(db.analysisDao().allIds()).contains(10L) // 장부 행이 남는다

        // 보호 표시 같은 다른 폴더 값은 그대로 두고, 다시 켜면 분석했던 결과가 그대로 살아난다.
        ledger.setFolderExcluded(2, excluded = false)
        assertThat(db.albumDao().folderAttr(2)?.isProtected).isTrue()
        val again = ledger.nextBatch(v, 0, emptyList(), 10).associateBy { it.media.ref.id }
        assertThat(again.keys).contains(11L)
        assertThat(again.getValue(10L).done[StageId.EMBED]).isEqualTo(1) // OCR 만 남음(다시 의미 분석하지 않는다)
        val back = ledger.progress(v).first()
        assertThat(back.total).isEqualTo(6)
        assertThat(back.doneOf(StageId.EMBED)).isEqualTo(1)
    }

    @Test fun versionBumpRequeuesAndResetClears() = runBlocking<Unit> {
        ledger.commit(listOf(StageRecord(2, StageId.EMBED, 1, RecordResult.Done(ComputeBackend.CPU))))
        val bumped = ledger.nextBatch(mapOf(StageId.EMBED to 2), 0, emptyList(), 10).map { it.media.ref.id }
        assertThat(bumped).contains(2L)
        ledger.commit(listOf(StageRecord(2, StageId.EMBED, 1, RecordResult.Done(ComputeBackend.CPU))))
        ledger.reset(listOf(2L))
        assertThat(ledger.nextBatch(mapOf(StageId.EMBED to 1), 0, emptyList(), 10).single { it.media.ref.id == 2L }.done[StageId.EMBED]).isEqualTo(0)
        assertThat(ledger.clearAll()).containsExactly(2L)
    }

    @Test fun reindexRecentResetsOneStageOrAll() = runBlocking<Unit> {
        // 최신순(휴지통 제외): 5, 2, 1, 3
        ledger.commit(listOf(2L, 5L).flatMap { listOf(StageRecord(it, StageId.EMBED, 1, RecordResult.Done(ComputeBackend.NPU)), StageRecord(it, StageId.OCR, 1, RecordResult.NotApplicable)) })
        assertThat(ledger.reindexRecent(1, StageId.OCR)).isEqualTo(1)
        val five = ledger.nextBatch(v, 0, emptyList(), 10).single { it.media.ref.id == 5L }
        assertThat(five.done[StageId.EMBED]).isEqualTo(1)
        assertThat(five.done[StageId.OCR]).isEqualTo(0)
        assertThat(ledger.nextBatch(v, 0, emptyList(), 10).map { it.media.ref.id }).doesNotContain(2L)
        assertThat(ledger.reindexRecent(2, null)).isEqualTo(2)
        assertThat(ledger.nextBatch(v, 0, emptyList(), 10).single { it.media.ref.id == 2L }.done[StageId.EMBED]).isEqualTo(0)
    }

    private fun media(id: Long, sortKey: Long, trashed: Boolean = false, video: Boolean = false, bucket: Long = 1) = MediaEntity(
        id = id,
        volumeName = "external_primary",
        mediaType = if (video) MediaTypes.VIDEO else MediaTypes.IMAGE,
        mime = if (video) "video/mp4" else "image/jpeg",
        displayName = "fake_$id.jpg",
        relativePath = "DCIM/Camera/",
        bucketId = bucket,
        bucketName = if (bucket == 1L) "Camera" else "Folder$bucket",
        dateTaken = sortKey,
        dateAdded = sortKey / 1000,
        dateModified = sortKey / 1000,
        generationModified = id,
        sortKey = sortKey,
        dayKey = 20260101,
        monthKey = 202601,
        sizeBytes = 1000 + id,
        width = 4000,
        height = 3000,
        orientation = 0,
        durationMs = if (video) 5000 else null,
        isTrashed = trashed,
        source = SourceCodes.CAMERA,
        screenshotApp = null,
        mediaSig = "sig$id",
    )
}
