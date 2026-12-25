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
 */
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
        WHERE m.is_trashed = 0 AND m.volume_present = 1 AND COALESCE(a.fail_count, 0) < :maxFailures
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

    @Query(
        """
        SELECT
          (SELECT COUNT(*) FROM media m JOIN analysis a ON a.media_id = m.id
             WHERE m.is_trashed = 0 AND m.volume_present = 1 AND a.embed_ver = :embedVersion AND :embedVersion > 0) AS analyzed,
          (SELECT COUNT(*) FROM media m WHERE m.is_trashed = 0 AND m.volume_present = 1) AS total
        """,
    )
    fun coverage(embedVersion: Int): Flow<CoverageRow>

    /** 글자 인식 범위(해당 없음으로 기록된 사진도 끝난 것으로 센다). */
    @Query(
        """
        SELECT
          (SELECT COUNT(*) FROM media m JOIN analysis a ON a.media_id = m.id
             WHERE m.is_trashed = 0 AND m.volume_present = 1 AND a.ocr_ver = :ocrVersion AND :ocrVersion > 0) AS analyzed,
          (SELECT COUNT(*) FROM media m WHERE m.is_trashed = 0 AND m.volume_present = 1) AS total
        """,
    )
    fun ocrCoverage(ocrVersion: Int): Flow<CoverageRow>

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
