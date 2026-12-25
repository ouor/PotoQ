package app.potoq.core.database.index

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.RoomRawQuery
import androidx.room.Transaction
import androidx.room.Upsert
import app.potoq.core.database.media.MediaEntity
import app.potoq.core.database.user.MediaFlagEntity
import app.potoq.core.database.user.PickProgressEntity
import app.potoq.core.database.user.SearchHistoryEntity
import kotlinx.coroutines.flow.Flow

/** 검색 기록(S-08). 표는 코어 B(user), DAO 는 검색 담당(코어 A). */
@Dao
interface SearchHistoryDao {
    @Query("SELECT * FROM search_history ORDER BY used_at DESC, id DESC LIMIT 10")
    fun recent(): Flow<List<SearchHistoryEntity>>

    @Query("SELECT * FROM search_history WHERE chips_json = :queryJson LIMIT 1")
    suspend fun find(queryJson: String): SearchHistoryEntity?

    @Insert
    suspend fun insert(e: SearchHistoryEntity): Long

    @Query("UPDATE search_history SET used_at = :usedAt WHERE id = :id")
    suspend fun touch(id: Long, usedAt: Long)

    @Query("DELETE FROM search_history WHERE id NOT IN (SELECT id FROM search_history ORDER BY used_at DESC, id DESC LIMIT 10)")
    suspend fun trim()

    @Query("DELETE FROM search_history WHERE id = :id")
    suspend fun delete(id: Long)

    /** 지운 행 수. */
    @Query("DELETE FROM search_history")
    suspend fun deleteAll(): Int

    /** 같은 질의(전체 JSON 동일)는 시각만 올린다. 10개 넘으면 오래된 것부터 지운다. */
    @Transaction
    suspend fun record(text: String, queryJson: String, now: Long) {
        val old = find(queryJson)
        if (old != null) touch(old.id, now) else insert(SearchHistoryEntity(text = text, chipsJson = queryJson, usedAt = now))
        trim()
    }
}

/** 고르기 진행(O-04). 표는 코어 B(user), DAO 는 정리 담당(코어 A). */
@Dao
interface PickProgressDao {
    @Query("SELECT * FROM pick_progress WHERE group_id = :groupId")
    suspend fun get(groupId: Long): PickProgressEntity?

    @Upsert
    suspend fun upsert(e: PickProgressEntity)

    @Query("DELETE FROM pick_progress WHERE group_id = :groupId")
    suspend fun delete(groupId: Long)

    /** 묶음이 사라진(지우기가 끝나 다시 만들어진) 진행 기록. */
    @Query("DELETE FROM pick_progress WHERE group_id NOT IN (SELECT id FROM similar_group)")
    suspend fun deleteOrphans()
}

/** 검색·정리 조회(코어 A). SQL 조건은 호출 쪽이 MediaFilterSql 로 만든다(보이는 사진 조건 포함). */
@Dao
interface IndexQueryDao {
    @RawQuery(observedEntities = [MediaEntity::class])
    suspend fun keys(query: RoomRawQuery): List<KeyRow>

    @RawQuery(observedEntities = [MediaEntity::class, MediaFlagEntity::class])
    suspend fun texts(query: RoomRawQuery): List<IdText>

    /** [OcrHit] 모양(media_id·norm·raw). 조건·순서·LIMIT 은 호출 쪽 SQL(리뷰 M3). */
    @RawQuery(observedEntities = [MediaEntity::class, OcrTextEntity::class])
    suspend fun ocrHits(query: RoomRawQuery): List<OcrHit>

    @RawQuery(observedEntities = [MediaEntity::class])
    suspend fun count(query: RoomRawQuery): Int

    /** [GroupingRow] 모양(id·크기·dHash·선명도). 열 이름은 IndexDao.groupingRows 와 같게. */
    @RawQuery(observedEntities = [MediaEntity::class, MediaFeaturesEntity::class])
    suspend fun features(query: RoomRawQuery): List<GroupingRow>

    @RawQuery(observedEntities = [MediaEntity::class])
    suspend fun sizes(query: RoomRawQuery): List<IdSize>

    /** 분석 범위(S-11): 보이는 사진 수와 그중 벡터가 있는 사진 수. */
    @Query(
        "SELECT (SELECT COUNT(*) FROM media m WHERE m.volume_present = 1 AND m.is_trashed = 0) AS total, " +
            "(SELECT COUNT(DISTINCT v.media_id) FROM vector_slot v JOIN media m ON m.id = v.media_id " +
            "WHERE m.volume_present = 1 AND m.is_trashed = 0) AS analyzed",
    )
    fun coverage(): Flow<CoverageRow>

    @Query(
        "SELECT (SELECT COUNT(*) FROM media m WHERE m.volume_present = 1 AND m.is_trashed = 0) AS total, " +
            "(SELECT COUNT(DISTINCT v.media_id) FROM vector_slot v JOIN media m ON m.id = v.media_id " +
            "WHERE m.volume_present = 1 AND m.is_trashed = 0) AS analyzed",
    )
    suspend fun coverageNow(): CoverageRow
}

data class OcrHit(
    @ColumnInfo(name = "media_id") val mediaId: Long,
    val norm: String,
    val raw: String,
)

data class KeyRow(
    @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(name = "day_key") val dayKey: Int,
    @ColumnInfo(name = "sort_key") val sortKey: Long,
)

data class IdSize(@ColumnInfo(name = "media_id") val mediaId: Long, @ColumnInfo(name = "size_bytes") val sizeBytes: Long)

data class CoverageRow(val total: Int, val analyzed: Int)
