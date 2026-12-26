package app.potoq.core.database.analysis

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * 분석 장부 접근(소유: 코어 C, 스키마 리뷰: 코어 B). 큐는 저장하지 않고 이 조회로 만든다(ARCHITECTURE 2.7):
 * 미러(`media`) LEFT JOIN 장부, 단계 버전이 현재 값과 다르고(합성 버전, r5 12) 실패 3회 미만, 휴지통·빠진 볼륨 제외.
 * 버전 인자를 0 으로 주면 그 단계는 조건에서 빠진다(준비 안 된 단계).
 *
 * 0.9.0: 분석 제외 폴더(`folder_attr.analysis_excluded`)의 사진은 큐·범위·진행률 어디에도 들지 않는다([NOT_EXCLUDED]).
 * 실패 3회로 큐에서 빠진 사진은 범위·진행률에서 "끝난 것" 으로 센다(진행률이 100% 에 닿게, 수는 [ProgressRow.failed]).
 */
/** 분석 제외 폴더가 아닌 사진(`m` = media 별칭). */
internal const val NOT_EXCLUDED =
    "NOT EXISTS(SELECT 1 FROM folder_attr fa WHERE fa.bucket_id = m.bucket_id AND fa.analysis_excluded = 1)"

@Dao
interface AnalysisDao {
    @Query(
        """
        SELECT m.id AS id, m.media_type AS mediaType, m.sort_key AS sortKey, m.day_key AS dayKey, m.mime AS mime,
               m.width AS width, m.height AS height, m.size_bytes AS sizeBytes, m.date_modified AS dateModified,
               m.source AS source, m.screenshot_app AS screenshotApp,
               COALESCE(a.embed_ver, 0) AS embedVer, COALESCE(a.quality_ver, 0) AS qualityVer,
               COALESCE(a.ocr_ver, 0) AS ocrVer, COALESCE(a.classify_ver, 0) AS classifyVer,
               COALESCE(a.fail_count, 0) AS failCount
        FROM media m LEFT JOIN analysis a ON a.media_id = m.id
        WHERE m.is_trashed = 0 AND m.volume_present = 1 AND COALESCE(a.fail_count, 0) < :maxFailures AND $NOT_EXCLUDED
          AND ((:embed > 0 AND COALESCE(a.embed_ver, 0) <> :embed) OR (:quality > 0 AND COALESCE(a.quality_ver, 0) <> :quality)
               OR (:ocr > 0 AND COALESCE(a.ocr_ver, 0) <> :ocr) OR (:classify > 0 AND COALESCE(a.classify_ver, 0) <> :classify))
        ORDER BY (m.id IN (:priority)) DESC, (m.sort_key >= :recentFrom) DESC, m.sort_key DESC, m.id DESC
        LIMIT :limit
        """,
    )
    suspend fun pending(
        embed: Int,
        quality: Int,
        ocr: Int,
        classify: Int,
        recentFrom: Long,
        priority: List<Long>,
        limit: Int,
        maxFailures: Int = 3,
    ): List<PendingRow>

    @Query("INSERT OR IGNORE INTO analysis(media_id, content_sig) VALUES(:mediaId, :contentSig)")
    suspend fun ensure(mediaId: Long, contentSig: String)

    @Query("UPDATE analysis SET embed_ver = :version, embed_backend = :backend, updated_at = :now WHERE media_id = :mediaId")
    suspend fun setEmbed(mediaId: Long, version: Int, backend: Int?, now: Long)

    @Query("UPDATE analysis SET quality_ver = :version, updated_at = :now WHERE media_id = :mediaId")
    suspend fun setQuality(mediaId: Long, version: Int, now: Long)

    @Query("UPDATE analysis SET ocr_ver = :version, ocr_state = :state, updated_at = :now WHERE media_id = :mediaId")
    suspend fun setOcr(mediaId: Long, version: Int, state: Int, now: Long)

    @Query("UPDATE analysis SET classify_ver = :version, updated_at = :now WHERE media_id = :mediaId")
    suspend fun setClassify(mediaId: Long, version: Int, now: Long)

    /** [code] 는 오류 코드만(경로·파일명 금지, r4). */
    @Query("UPDATE analysis SET fail_count = fail_count + 1, last_error = :code, updated_at = :now WHERE media_id = :mediaId")
    suspend fun addFailure(mediaId: Long, code: String, now: Long)

    @Query(
        """
        UPDATE analysis SET embed_ver = 0, embed_backend = NULL, quality_ver = 0, ocr_ver = 0, ocr_state = NULL,
               classify_ver = 0, fail_count = 0, last_error = NULL, content_sig = :contentSig, updated_at = :now
        WHERE media_id = :mediaId
        """,
    )
    suspend fun reset(mediaId: Long, contentSig: String, now: Long)

    @Query("SELECT COALESCE(size_bytes, 0) || ':' || COALESCE(date_modified, 0) FROM media WHERE id = :mediaId")
    suspend fun contentSig(mediaId: Long): String?

    @Query("SELECT media_id FROM analysis")
    suspend fun allIds(): List<Long>

    /** 최신순 사진 id(휴지통·빠진 볼륨 제외). 디버그 `analysis reindex N` 용. */
    @Query("SELECT id FROM media WHERE is_trashed = 0 AND volume_present = 1 ORDER BY sort_key DESC, id DESC LIMIT :limit")
    suspend fun recentMediaIds(limit: Int): List<Long>

    /** 실패 기록만 지운다(단계 하나 다시 돌릴 때 큐에서 빠지지 않게). */
    @Query("UPDATE analysis SET fail_count = 0, last_error = NULL, updated_at = :now WHERE media_id = :mediaId")
    suspend fun clearFailures(mediaId: Long, now: Long)

    @Query("UPDATE analysis SET ocr_ver = 0, ocr_state = NULL, updated_at = :now WHERE media_id = :mediaId")
    suspend fun clearOcr(mediaId: Long, now: Long)

    @Query("DELETE FROM analysis")
    suspend fun clear()

    /** 의미 분석 범위: 현재 버전으로 끝났거나 실패로 빠진 사진 / 분석 대상 전체(동영상 포함, 제외 폴더 빼고). */
    @Query(
        """
        SELECT
          (SELECT COUNT(*) FROM media m JOIN analysis a ON a.media_id = m.id
             WHERE m.is_trashed = 0 AND m.volume_present = 1 AND $NOT_EXCLUDED AND :embedVersion > 0
               AND (a.embed_ver = :embedVersion OR a.fail_count >= :maxFailures)) AS analyzed,
          (SELECT COUNT(*) FROM media m WHERE m.is_trashed = 0 AND m.volume_present = 1 AND $NOT_EXCLUDED) AS total
        """,
    )
    fun coverage(embedVersion: Int, maxFailures: Int = 3): Flow<CoverageRow>

    /** 글자 인식 범위(해당 없음으로 기록된 사진, 실패로 빠진 사진도 끝난 것으로 센다). */
    @Query(
        """
        SELECT
          (SELECT COUNT(*) FROM media m JOIN analysis a ON a.media_id = m.id
             WHERE m.is_trashed = 0 AND m.volume_present = 1 AND $NOT_EXCLUDED AND :ocrVersion > 0
               AND (a.ocr_ver = :ocrVersion OR a.fail_count >= :maxFailures)) AS analyzed,
          (SELECT COUNT(*) FROM media m WHERE m.is_trashed = 0 AND m.volume_present = 1 AND $NOT_EXCLUDED) AS total
        """,
    )
    fun ocrCoverage(ocrVersion: Int, maxFailures: Int = 3): Flow<CoverageRow>

    /**
     * 단계별 진행(배너·설정). 단계마다 "끝남" = 현재 버전으로 기록됨 또는 실패로 빠짐. 버전 0(준비 안 된 단계)은 모두 끝난 것으로 센다.
     * [ProgressRow.pending] = 큐([pending])에 남은 사진 수. 0 이면 할 일이 없다.
     */
    @Query(
        """
        SELECT COUNT(*) AS total,
          COALESCE(SUM(COALESCE(a.fail_count, 0) >= :maxFailures), 0) AS failed,
          COALESCE(SUM(:embed = 0 OR COALESCE(a.fail_count, 0) >= :maxFailures OR COALESCE(a.embed_ver, 0) = :embed), 0) AS embedDone,
          COALESCE(SUM(:quality = 0 OR COALESCE(a.fail_count, 0) >= :maxFailures OR COALESCE(a.quality_ver, 0) = :quality), 0) AS qualityDone,
          COALESCE(SUM(:ocr = 0 OR COALESCE(a.fail_count, 0) >= :maxFailures OR COALESCE(a.ocr_ver, 0) = :ocr), 0) AS ocrDone,
          COALESCE(SUM(:classify = 0 OR COALESCE(a.fail_count, 0) >= :maxFailures OR COALESCE(a.classify_ver, 0) = :classify), 0) AS classifyDone,
          COALESCE(SUM(COALESCE(a.fail_count, 0) < :maxFailures
            AND ((:embed > 0 AND COALESCE(a.embed_ver, 0) <> :embed) OR (:quality > 0 AND COALESCE(a.quality_ver, 0) <> :quality)
                 OR (:ocr > 0 AND COALESCE(a.ocr_ver, 0) <> :ocr) OR (:classify > 0 AND COALESCE(a.classify_ver, 0) <> :classify))), 0) AS pending
        FROM media m LEFT JOIN analysis a ON a.media_id = m.id
        WHERE m.is_trashed = 0 AND m.volume_present = 1 AND $NOT_EXCLUDED
        """,
    )
    fun progress(embed: Int, quality: Int, ocr: Int, classify: Int, maxFailures: Int = 3): Flow<ProgressRow>

    /** 분석 제외 폴더에 있는데 장부 기록이 남은 사진(결과를 지울 대상). 보통 비어 있다. */
    @Query(
        """
        SELECT m.id AS mediaId, m.day_key AS dayKey FROM media m JOIN analysis a ON a.media_id = m.id
        WHERE EXISTS(SELECT 1 FROM folder_attr fa WHERE fa.bucket_id = m.bucket_id AND fa.analysis_excluded = 1)
        LIMIT :limit
        """,
    )
    suspend fun excludedWithLedger(limit: Int): List<ExcludedRow>

    @Query("DELETE FROM analysis WHERE media_id IN (:mediaIds)")
    suspend fun deleteLedger(mediaIds: List<Long>)

    /** 폴더 분석 제외 켜기·끄기. 보호·보관 값은 그대로 둔다. */
    @Query(
        """
        INSERT INTO folder_attr(bucket_id, analysis_excluded) VALUES(:bucketId, :excluded)
        ON CONFLICT(bucket_id) DO UPDATE SET analysis_excluded = :excluded
        """,
    )
    suspend fun setFolderExcluded(bucketId: Long, excluded: Boolean)

    @Transaction
    suspend fun inTransaction(block: suspend AnalysisDao.() -> Unit) = block()
}

data class PendingRow(
    val id: Long,
    val mediaType: Int,
    val sortKey: Long,
    val dayKey: Int,
    val mime: String?,
    val width: Int?,
    val height: Int?,
    val sizeBytes: Long?,
    val dateModified: Long?,
    val source: Int,
    val screenshotApp: String?,
    val embedVer: Int,
    val qualityVer: Int,
    val ocrVer: Int,
    val classifyVer: Int,
    val failCount: Int,
)

data class ExcludedRow(val mediaId: Long, val dayKey: Int)

data class ProgressRow(
    val total: Int,
    val failed: Int,
    val embedDone: Int,
    val qualityDone: Int,
    val ocrDone: Int,
    val classifyDone: Int,
    val pending: Int,
)

data class CoverageRow(
    @ColumnInfo(name = "analyzed") val analyzed: Int,
    @ColumnInfo(name = "total") val total: Int,
)

/** `analysis.ocr_state` 코드(코어 C). */
object OcrStates {
    const val NOT_APPLICABLE = 0
    const val DONE = 1
    const val FAILED = 2
}

/** `analysis.embed_backend` 코드. */
object BackendCodes {
    const val NPU = 1
    const val CPU = 2
}
