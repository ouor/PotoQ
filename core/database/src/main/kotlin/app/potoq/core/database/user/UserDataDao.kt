package app.potoq.core.database.user

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

data class AlbumCount(
    @ColumnInfo(name = "album_id") val albumId: Long,
    val count: Int,
    @ColumnInfo(name = "cover_id") val coverId: Long?,
    @ColumnInfo(name = "cover_type") val coverType: Int?,
)

/** media_id 가 바뀐 사용자 데이터 행(서명으로 다시 잇는 대상). */
data class Orphan(@ColumnInfo(name = "media_id") val mediaId: Long, @ColumnInfo(name = "media_sig") val mediaSig: String)

@Dao
interface AlbumDao {
    @Insert
    suspend fun insert(album: AlbumEntity): Long

    @Query("SELECT * FROM album WHERE id = :id")
    suspend fun byId(id: Long): AlbumEntity?

    @Query("SELECT * FROM album WHERE id = :id")
    fun observe(id: Long): Flow<AlbumEntity?>

    @Query("SELECT * FROM album ORDER BY type, COALESCE(sort_order, 0), created_at DESC")
    fun observeAll(): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM album WHERE type = :type")
    suspend fun byType(type: Int): List<AlbumEntity>

    @Query("UPDATE album SET name = :name, updated_at = :now WHERE id = :id")
    suspend fun rename(id: Long, name: String, now: Long)

    @Query("UPDATE album SET is_protected = :on, updated_at = :now WHERE id = :id")
    suspend fun setProtected(id: Long, on: Boolean, now: Long)

    @Query("UPDATE album SET is_archived = :on, updated_at = :now WHERE id = :id")
    suspend fun setArchived(id: Long, on: Boolean, now: Long)

    @Query("UPDATE album SET query_json = :json, updated_at = :now WHERE id = :id")
    suspend fun setQuery(id: Long, json: String?, now: Long)

    @Query("DELETE FROM album WHERE id = :id")
    suspend fun delete(id: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertItems(items: List<AlbumItemEntity>)

    @Query("DELETE FROM album_item WHERE album_id = :albumId AND media_id IN (:ids)")
    suspend fun deleteItems(albumId: Long, ids: List<Long>)

    @Query("SELECT media_id FROM album_item WHERE album_id = :albumId")
    suspend fun itemIds(albumId: Long): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertExclusions(items: List<AlbumExclusionEntity>)

    @Query("DELETE FROM album_exclusion WHERE album_id = :albumId AND media_id IN (:ids)")
    suspend fun deleteExclusions(albumId: Long, ids: List<Long>)

    @Query("SELECT media_id FROM album_exclusion WHERE album_id = :albumId")
    suspend fun exclusionIds(albumId: Long): List<Long>

    /** 앨범별 보이는 사진 수와 대표(가장 최근) 사진. 보관 여부와 무관하게 센다(앨범 안에서는 보관 사진도 보인다, L-16). */
    @Query(
        """
        SELECT ai.album_id AS album_id, COUNT(*) AS count,
               (SELECT m2.id FROM album_item ai2 JOIN media m2 ON m2.id = ai2.media_id
                 WHERE ai2.album_id = ai.album_id AND m2.volume_present = 1 AND m2.is_trashed = 0 ORDER BY m2.sort_key DESC LIMIT 1) AS cover_id,
               (SELECT m2.media_type FROM album_item ai2 JOIN media m2 ON m2.id = ai2.media_id
                 WHERE ai2.album_id = ai.album_id AND m2.volume_present = 1 AND m2.is_trashed = 0 ORDER BY m2.sort_key DESC LIMIT 1) AS cover_type
        FROM album_item ai JOIN media m ON m.id = ai.media_id
        WHERE m.volume_present = 1 AND m.is_trashed = 0
        GROUP BY ai.album_id
        """,
    )
    fun observeCounts(): Flow<List<AlbumCount>>

    // ---- 분류 수정 ----

    @Upsert
    suspend fun putOverrides(rows: List<CategoryOverrideEntity>)

    // ---- 폴더 표시 ----

    @Query("SELECT * FROM folder_attr WHERE bucket_id = :bucketId")
    suspend fun folderAttr(bucketId: Long): FolderAttrEntity?

    @Upsert
    suspend fun putFolderAttr(attr: FolderAttrEntity)
}

@Dao
interface MediaFlagDao {
    @Query("SELECT * FROM media_flag WHERE media_id = :id")
    suspend fun get(id: Long): MediaFlagEntity?

    @Query("SELECT memo FROM media_flag WHERE media_id = :id")
    fun observeMemo(id: Long): Flow<String?>

    @Upsert
    suspend fun put(rows: List<MediaFlagEntity>)

    @Query("DELETE FROM media_flag WHERE is_archived = 0 AND memo IS NULL")
    suspend fun deleteEmpty()

    @Query("SELECT media_id FROM media_flag WHERE media_id IN (:ids) AND is_archived = 1")
    suspend fun archivedAmong(ids: List<Long>): List<Long>
}

@Dao
interface BasketDao {
    @Query("SELECT * FROM basket_item ORDER BY position")
    fun observe(): Flow<List<BasketItemEntity>>

    @Query("SELECT * FROM basket_item ORDER BY position")
    suspend fun all(): List<BasketItemEntity>

    @Query("DELETE FROM basket_item")
    suspend fun clear()

    @Insert
    suspend fun insertAll(rows: List<BasketItemEntity>)

    /** 순서 전체를 다시 쓴다(수십~수백 장이라 충분히 빠르다). */
    @Transaction
    suspend fun replace(rows: List<BasketItemEntity>) {
        clear()
        insertAll(rows.mapIndexed { i, r -> r.copy(position = i) })
    }
}

@Dao
interface SentRecordDao {
    @Insert
    suspend fun insert(rows: List<SentRecordEntity>)

    @Query("SELECT * FROM sent_record WHERE media_id = :id ORDER BY sent_at DESC")
    fun observeFor(id: Long): Flow<List<SentRecordEntity>>

    @Query("DELETE FROM sent_record WHERE id = :id")
    suspend fun delete(id: Long)

    /** 최근 보낸 앱(패키지별 마지막 시각 순). */
    @Query("SELECT target_package, target_label, MAX(sent_at) AS last_sent FROM sent_record GROUP BY target_package ORDER BY last_sent DESC LIMIT :limit")
    fun observeRecentTargets(limit: Int): Flow<List<RecentTarget>>
}

data class RecentTarget(
    @ColumnInfo(name = "target_package") val targetPackage: String,
    @ColumnInfo(name = "target_label") val targetLabel: String,
    @ColumnInfo(name = "last_sent") val lastSent: Long,
)

/**
 * 사용자 데이터 재연결(ARCHITECTURE 4.1). 동기화 뒤에 부른다: media 에 없는 media_id 를 가진 행 중
 * 같은 서명의 media 행이 있으면 새 id 로 바꾼다. 테이블마다 같은 규칙.
 */
@Dao
interface RelinkDao {
    @Query(
        """
        SELECT media_id, media_sig FROM album_item WHERE media_sig IS NOT NULL AND media_id NOT IN (SELECT id FROM media)
        UNION SELECT media_id, media_sig FROM album_exclusion WHERE media_sig IS NOT NULL AND media_id NOT IN (SELECT id FROM media)
        UNION SELECT media_id, media_sig FROM category_override WHERE media_sig IS NOT NULL AND media_id NOT IN (SELECT id FROM media)
        UNION SELECT media_id, media_sig FROM media_flag WHERE media_sig IS NOT NULL AND media_id NOT IN (SELECT id FROM media)
        UNION SELECT media_id, media_sig FROM basket_item WHERE media_sig IS NOT NULL AND media_id NOT IN (SELECT id FROM media)
        UNION SELECT media_id, media_sig FROM sent_record WHERE media_sig IS NOT NULL AND media_id NOT IN (SELECT id FROM media)
        """,
    )
    suspend fun orphans(): List<Orphan>

    @Query("UPDATE OR IGNORE album_item SET media_id = :to WHERE media_id = :from")
    suspend fun albumItem(from: Long, to: Long)

    @Query("UPDATE OR IGNORE album_exclusion SET media_id = :to WHERE media_id = :from")
    suspend fun albumExclusion(from: Long, to: Long)

    @Query("UPDATE OR IGNORE category_override SET media_id = :to WHERE media_id = :from")
    suspend fun categoryOverride(from: Long, to: Long)

    @Query("UPDATE OR IGNORE media_flag SET media_id = :to WHERE media_id = :from")
    suspend fun mediaFlag(from: Long, to: Long)

    @Query("UPDATE OR IGNORE basket_item SET media_id = :to WHERE media_id = :from")
    suspend fun basketItem(from: Long, to: Long)

    @Query("UPDATE sent_record SET media_id = :to WHERE media_id = :from")
    suspend fun sentRecord(from: Long, to: Long)

    @Transaction
    suspend fun relink(from: Long, to: Long) {
        albumItem(from, to)
        albumExclusion(from, to)
        categoryOverride(from, to)
        mediaFlag(from, to)
        basketItem(from, to)
        sentRecord(from, to)
    }
}
