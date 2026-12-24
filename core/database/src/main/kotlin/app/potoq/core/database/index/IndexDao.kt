package app.potoq.core.database.index

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.RoomRawQuery
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** 코어 A 테이블 DAO(`vector_slot`, `media_features`, `ocr_text`, `search_fts`, `similar_*`). */
@Dao
interface IndexDao {
    // ---- vector_slot ----
    @Query("SELECT * FROM vector_slot")
    suspend fun allSlots(): List<VectorSlotEntity>

    @Query("SELECT * FROM vector_slot WHERE media_id IN (:mediaIds)")
    suspend fun slotsOf(mediaIds: List<Long>): List<VectorSlotEntity>

    @Upsert
    suspend fun upsertSlots(rows: List<VectorSlotEntity>)

    @Query("DELETE FROM vector_slot WHERE media_id IN (:mediaIds)")
    suspend fun deleteSlotsOf(mediaIds: List<Long>)

    @Transaction
    suspend fun replaceSlots(mediaId: Long, rows: List<VectorSlotEntity>) {
        deleteSlotsOf(listOf(mediaId))
        upsertSlots(rows)
    }

    @Query("SELECT COUNT(DISTINCT media_id) FROM vector_slot")
    fun observeEmbeddedCount(): Flow<Int>

    @Query("SELECT COUNT(DISTINCT media_id) FROM vector_slot")
    suspend fun embeddedCount(): Int

    @Query("SELECT COUNT(*) FROM vector_slot WHERE backend = :backend")
    suspend fun countByBackend(backend: Int): Int

    // ---- media_features (단계별로 자기 열만 쓴다) ----
    @Query("INSERT OR IGNORE INTO media_features(media_id) VALUES (:mediaId)")
    suspend fun ensureFeatures(mediaId: Long)

    @Query("UPDATE media_features SET dhash = :dhash, sharpness = :sharpness, luma_mean = :lumaMean, luma_std = :lumaStd, text_score = :textScore WHERE media_id = :mediaId")
    suspend fun setQualityRaw(mediaId: Long, dhash: Long?, sharpness: Float?, lumaMean: Float?, lumaStd: Float?, textScore: Float?)

    @Transaction
    suspend fun setQuality(mediaId: Long, dhash: Long?, sharpness: Float?, lumaMean: Float?, lumaStd: Float?, textScore: Float?) {
        ensureFeatures(mediaId)
        setQualityRaw(mediaId, dhash, sharpness, lumaMean, lumaStd, textScore)
    }

    @Query("UPDATE media_features SET category = :category, category_score = :score WHERE media_id = :mediaId")
    suspend fun setCategoryRaw(mediaId: Long, category: Int?, score: Float?)

    @Transaction
    suspend fun setCategory(mediaId: Long, category: Int?, score: Float?) {
        ensureFeatures(mediaId)
        setCategoryRaw(mediaId, category, score)
    }

    @Query("SELECT * FROM media_features WHERE media_id IN (:mediaIds)")
    suspend fun features(mediaIds: List<Long>): List<MediaFeaturesEntity>

    @Query("UPDATE media_features SET dhash = NULL, sharpness = NULL, luma_mean = NULL, luma_std = NULL, text_score = NULL, category = NULL, category_score = NULL WHERE media_id IN (:mediaIds)")
    suspend fun clearFeatures(mediaIds: List<Long>)

    // ---- ocr_text / search_fts ----
    @Upsert
    suspend fun upsertOcr(row: OcrTextEntity)

    @Query("SELECT * FROM ocr_text WHERE media_id = :mediaId")
    suspend fun ocr(mediaId: Long): OcrTextEntity?

    @Query("SELECT media_id, norm FROM ocr_text WHERE media_id IN (:mediaIds)")
    suspend fun ocrNorms(mediaIds: List<Long>): List<IdText>

    @Query("SELECT o.media_id, o.norm FROM ocr_text o JOIN media m ON m.id = o.media_id WHERE o.norm LIKE '%' || :needle || '%' AND m.volume_present = 1 AND m.is_trashed = 0 LIMIT :limit")
    suspend fun ocrLike(needle: String, limit: Int): List<IdText>

    @Query("DELETE FROM ocr_text WHERE media_id IN (:mediaIds)")
    suspend fun deleteOcr(mediaIds: List<Long>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFts(row: SearchFtsEntity)

    /** rowid 는 [ftsRowId] 규칙이라 media_id(색인 없음) 대신 rowid 로 지운다(전체 훑기 없음). */
    @Query("DELETE FROM search_fts WHERE rowid IN (:rowIds)")
    suspend fun deleteFtsRows(rowIds: List<Long>)

    suspend fun deleteFts(mediaIds: List<Long>) {
        mediaIds.chunked(SQL_CHUNK / FTS_KINDS.size).forEach { chunk ->
            deleteFtsRows(chunk.flatMap { id -> FTS_KINDS.map { ftsRowId(id, it) } })
        }
    }

    /** [match] 는 FTS MATCH 식(호출 쪽이 따옴표로 감싼 조각들). 휴지통·빠진 볼륨 사진은 거른다. */
    @Query(
        "SELECT DISTINCT f.media_id FROM search_fts f JOIN media m ON m.id = f.media_id " +
            "WHERE f.grams MATCH :match AND m.volume_present = 1 AND m.is_trashed = 0 LIMIT :limit",
    )
    suspend fun ftsMatch(match: String, limit: Int): List<Long>

    @Transaction
    suspend fun putOcr(row: OcrTextEntity, grams: String) {
        deleteFts(listOf(row.mediaId))
        upsertOcr(row)
        if (grams.isNotEmpty()) insertFts(SearchFtsEntity(rowId = ftsRowId(row.mediaId, FTS_KIND_OCR), grams = grams, mediaId = row.mediaId, kind = FTS_KIND_OCR))
    }

    @Transaction
    suspend fun forgetText(mediaIds: List<Long>) {
        deleteFts(mediaIds)
        deleteOcr(mediaIds)
    }

    // ---- similar_group / similar_member ----
    @Insert
    suspend fun insertGroup(row: SimilarGroupEntity): Long

    @Insert
    suspend fun insertMembers(rows: List<SimilarMemberEntity>)

    @Query("DELETE FROM similar_group WHERE kind = :kind AND day_key IN (:dayKeys)")
    suspend fun deleteGroups(kind: Int, dayKeys: List<Int>)

    @Transaction
    suspend fun replaceGroups(kind: Int, dayKeys: List<Int>, groups: List<Pair<SimilarGroupEntity, List<SimilarMemberEntity>>>) {
        deleteGroups(kind, dayKeys)
        for ((g, members) in groups) {
            val id = insertGroup(g)
            insertMembers(members.map { it.copy(groupId = id) })
        }
    }

    @Query("SELECT * FROM similar_group WHERE id = :id")
    suspend fun group(id: Long): SimilarGroupEntity?

    @Query("SELECT * FROM similar_member WHERE group_id = :groupId ORDER BY position")
    suspend fun members(groupId: Long): List<SimilarMemberEntity>

    @RawQuery(observedEntities = [SimilarGroupEntity::class, SimilarMemberEntity::class])
    suspend fun groupRows(query: RoomRawQuery): List<SimilarGroupEntity>

    @RawQuery
    suspend fun ids(query: RoomRawQuery): List<IdOnly>

    companion object {
        const val FTS_KIND_OCR = 1

        /** 지금 쓰는 FTS kind 전부(지울 때 rowid 를 만든다). 0..7 안에서 늘린다. */
        val FTS_KINDS = listOf(FTS_KIND_OCR)
        private const val SQL_CHUNK = 900

        /** search_fts rowid = media_id·8 + kind(코어 B 리뷰: rowid 로 지우기). */
        fun ftsRowId(mediaId: Long, kind: Int): Long {
            require(kind in 0..7)
            return mediaId * 8 + kind
        }
        const val GROUP_BURST = 1
        const val GROUP_DUPLICATE = 2
        const val BACKEND_NPU = 1
        const val BACKEND_CPU = 2
    }
}

data class IdText(@ColumnInfo(name = "media_id") val mediaId: Long, val norm: String)

data class IdOnly(val id: Long)
