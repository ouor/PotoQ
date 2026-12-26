package app.potoq.core.analysis.engine

import app.potoq.core.analysis.api.PendingMedia
import app.potoq.core.analysis.api.StageId
import app.potoq.core.database.analysis.AnalysisDao
import app.potoq.core.database.analysis.BackendCodes
import app.potoq.core.database.analysis.OcrStates
import app.potoq.core.database.analysis.PendingRow
import app.potoq.core.database.media.MediaTypes
import app.potoq.core.database.media.SourceCodes
import app.potoq.core.model.ComputeBackend
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.model.MediaSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/** [AnalysisLedger] 의 Room 구현(`analysis` 테이블). 단계 → 열: EMBED=embed, QUALITY=quality, OCR=ocr, CLASSIFY=classify. */
class RoomAnalysisLedger @Inject constructor(
    private val dao: AnalysisDao,
) : AnalysisLedger {
    private val now: () -> Long = System::currentTimeMillis

    override suspend fun nextBatch(
        versions: Map<StageId, Int>,
        recentFromSortKey: Long,
        priorityIds: Collection<Long>,
        limit: Int,
    ): List<LedgerItem> = dao.pending(
        embed = versions[StageId.EMBED] ?: 0,
        quality = versions[StageId.QUALITY] ?: 0,
        ocr = versions[StageId.OCR] ?: 0,
        classify = versions[StageId.CLASSIFY] ?: 0,
        recentFrom = recentFromSortKey,
        priority = priorityIds.take(MAX_PRIORITY),
        limit = limit,
    ).map { it.toItem() }

    override suspend fun commit(records: List<StageRecord>) {
        if (records.isEmpty()) return
        val t = now()
        dao.inTransaction {
            for (r in records) {
                ensure(r.mediaId, contentSig(r.mediaId) ?: "0:0")
                when (val res = r.result) {
                    is RecordResult.Failed -> addFailure(r.mediaId, res.code, t)
                    is RecordResult.Done -> set(r, res.backend, OcrStates.DONE, t)
                    RecordResult.NotApplicable -> set(r, null, OcrStates.NOT_APPLICABLE, t)
                }
            }
        }
    }

    private suspend fun AnalysisDao.set(r: StageRecord, backend: ComputeBackend?, ocrState: Int, t: Long) {
        when (r.stage) {
            StageId.EMBED -> setEmbed(r.mediaId, r.version, backend?.code(), t)
            StageId.QUALITY -> setQuality(r.mediaId, r.version, t)
            StageId.OCR -> setOcr(r.mediaId, r.version, ocrState, t)
            StageId.CLASSIFY -> setClassify(r.mediaId, r.version, t)
        }
    }

    override suspend fun reset(mediaIds: Collection<Long>) {
        val t = now()
        dao.inTransaction { mediaIds.forEach { id -> reset(id, contentSig(id) ?: "0:0", t) } }
    }

    override fun coverage(embedVersion: Int): Flow<LedgerCoverage> =
        dao.coverage(embedVersion).map { LedgerCoverage(it.analyzed, it.total) }

    fun ocrCoverage(ocrVersion: Int): Flow<LedgerCoverage> =
        dao.ocrCoverage(ocrVersion).map { LedgerCoverage(it.analyzed, it.total) }

    /** 단계별 진행([versions] 에 없는 단계는 버전 0 = 끝난 것으로 센다). */
    fun progress(versions: Map<StageId, Int>): Flow<LedgerProgress> = dao.progress(
        embed = versions[StageId.EMBED] ?: 0,
        quality = versions[StageId.QUALITY] ?: 0,
        ocr = versions[StageId.OCR] ?: 0,
        classify = versions[StageId.CLASSIFY] ?: 0,
    ).map { r ->
        LedgerProgress(
            total = r.total,
            failed = r.failed,
            done = mapOf(
                StageId.EMBED to r.embedDone,
                StageId.QUALITY to r.qualityDone,
                StageId.OCR to r.ocrDone,
                StageId.CLASSIFY to r.classifyDone,
            ),
            pending = r.pending,
        )
    }

    /** 폴더 분석 제외 켜기·끄기. 결과 지우기는 실행기가 [excludedWithLedger] 로 따로 한다. */
    suspend fun setFolderExcluded(bucketId: Long, excluded: Boolean) = dao.setFolderExcluded(bucketId, excluded)

    /** 제외 폴더에 있는데 장부 기록이 남은 사진(id, day_key). 한 번에 [limit] 장까지. */
    suspend fun excludedWithLedger(limit: Int = 900): List<Pair<Long, Int>> =
        dao.excludedWithLedger(limit).map { it.mediaId to it.dayKey }

    /** 장부 행을 지운다(다시 포함되면 처음부터 분석 대상). */
    suspend fun deleteRows(mediaIds: Collection<Long>) {
        if (mediaIds.isEmpty()) return
        dao.inTransaction { mediaIds.toList().chunked(900).forEach { deleteLedger(it) } }
    }

    /**
     * 최신 [limit]장을 다시 분석 대상으로(디버그 `analysis reindex`). [stage] 가 null 이면 모든 단계([reset] 과 같음),
     * 아니면 그 단계 버전만 0 으로. 결과 테이블은 다음 배치가 덮어쓴다. 바꾼 사진 수를 돌려준다.
     */
    suspend fun reindexRecent(limit: Int, stage: StageId?): Int {
        val ids = dao.recentMediaIds(limit)
        if (stage == null) {
            reset(ids)
            return ids.size
        }
        val t = now()
        dao.inTransaction {
            ids.forEach { id ->
                ensure(id, contentSig(id) ?: "0:0")
                clearFailures(id, t)
                when (stage) {
                    StageId.EMBED -> setEmbed(id, 0, null, t)
                    StageId.QUALITY -> setQuality(id, 0, t)
                    StageId.OCR -> clearOcr(id, t)
                    StageId.CLASSIFY -> setClassify(id, 0, t)
                }
            }
        }
        return ids.size
    }

    /** 분석 결과 지우기(X-04): 장부 전체를 비우고, 기록이 있던 사진 id 를 돌려준다(단계별 forget 용). */
    suspend fun clearAll(): List<Long> {
        val ids = dao.allIds()
        dao.clear()
        return ids
    }

    private fun ComputeBackend.code() = when (this) {
        ComputeBackend.NPU -> BackendCodes.NPU
        ComputeBackend.CPU -> BackendCodes.CPU
    }

    private fun PendingRow.toItem(): LedgerItem {
        val src = when (source) {
            SourceCodes.CAMERA -> MediaSource.CAMERA
            SourceCodes.KAKAO -> MediaSource.KAKAO
            SourceCodes.SCREENSHOT -> MediaSource.SCREENSHOT
            SourceCodes.DOWNLOAD -> MediaSource.DOWNLOAD
            else -> MediaSource.OTHER
        }
        val media = PendingMedia(
            ref = MediaRef(id, if (mediaType == MediaTypes.VIDEO) MediaKind.VIDEO else MediaKind.IMAGE),
            sortKey = sortKey,
            dayKey = dayKey,
            mime = mime.orEmpty(),
            width = width ?: 0,
            height = height ?: 0,
            sizeBytes = sizeBytes ?: 0,
            source = src,
            isScreenshot = src == MediaSource.SCREENSHOT,
            screenshotApp = screenshotApp,
        )
        val done = buildMap {
            put(StageId.EMBED, embedVer)
            put(StageId.QUALITY, qualityVer)
            put(StageId.OCR, ocrVer)
            put(StageId.CLASSIFY, classifyVer)
        }
        return LedgerItem(media, done, failCount)
    }

    private companion object {
        /** SQLite 변수 한도 안. 넘치는 우선 id 는 다음 배치에서. */
        const val MAX_PRIORITY = 256
    }
}
