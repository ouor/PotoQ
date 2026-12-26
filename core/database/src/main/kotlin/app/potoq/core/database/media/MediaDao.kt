package app.potoq.core.database.media

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.RoomRawQuery
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** 그리드·뷰어 한 칸([MediaFilterSql.ROW_COLUMNS]). `MediaItem` 으로 바꾸는 것은 `:core:data`. */
data class MediaRow(
    val id: Long,
    @ColumnInfo(name = "media_type") val mediaType: Int,
    @ColumnInfo(name = "sort_key") val sortKey: Long,
    @ColumnInfo(name = "day_key") val dayKey: Int,
    val width: Int?,
    val height: Int?,
    val orientation: Int?,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long?,
    @ColumnInfo(name = "duration_ms") val durationMs: Long?,
    @ColumnInfo(name = "is_favorite") val isFavorite: Boolean,
    val source: Int,
    val mime: String?,
    @ColumnInfo(name = "motion_kind") val motionKind: Int?,
    @ColumnInfo(name = "is_sent") val isSent: Boolean,
)

data class DayCount(@ColumnInfo(name = "day_key") val dayKey: Int, val count: Int)

/** 동기화 비교용(id → 내용 서명·휴지통 여부). */
data class MediaStamp(
    val id: Long,
    @ColumnInfo(name = "is_trashed") val isTrashed: Boolean,
    @ColumnInfo(name = "date_modified") val dateModified: Long?,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long?,
    // 미러가 MediaStore 밖에서 채우는 열(분석·판별). 동기화 upsert 가 지우지 않도록 옮겨 담는다.
    @ColumnInfo(name = "lat_e7") val latE7: Int?,
    @ColumnInfo(name = "lon_e7") val lonE7: Int?,
    @ColumnInfo(name = "motion_kind") val motionKind: Int?,
    @ColumnInfo(name = "motion_offset") val motionOffset: Long?,
    @ColumnInfo(name = "motion_length") val motionLength: Long?,
)

data class FolderRow(
    @ColumnInfo(name = "bucket_id") val bucketId: Long,
    @ColumnInfo(name = "bucket_name") val bucketName: String?,
    @ColumnInfo(name = "relative_path") val relativePath: String?,
    val count: Int,
    @ColumnInfo(name = "cover_id") val coverId: Long,
    @ColumnInfo(name = "cover_type") val coverType: Int,
    @ColumnInfo(name = "latest") val latest: Long,
    @ColumnInfo(name = "is_protected") val isProtected: Boolean,
    @ColumnInfo(name = "is_archived") val isArchived: Boolean,
    @ColumnInfo(name = "analysis_excluded") val analysisExcluded: Boolean = false,
)

/** 정렬 위치 계산용. */
data class SortPosition(val id: Long, @ColumnInfo(name = "sort_key") val sortKey: Long, @ColumnInfo(name = "day_key") val dayKey: Int)

/** 바인딩 인자를 붙인 원시 질의. [MediaFilterSql] 결과를 그대로 넘긴다. */
fun rawQuery(sql: String, args: List<Any>): RoomRawQuery = RoomRawQuery(sql) { stmt ->
    args.forEachIndexed { i, arg ->
        when (arg) {
            is Long -> stmt.bindLong(i + 1, arg)
            is Int -> stmt.bindLong(i + 1, arg.toLong())
            is Boolean -> stmt.bindLong(i + 1, if (arg) 1 else 0)
            is String -> stmt.bindText(i + 1, arg)
            is Double -> stmt.bindDouble(i + 1, arg)
            else -> error("bind type ${arg::class}")
        }
    }
}

@Dao
interface MediaDao {
    // ---- 동기화(쓰기: :core:media 만) ----

    /** REPLACE 가 아니라 UPSERT: 행을 지웠다 넣지 않으므로 분석 테이블 FK(ON DELETE CASCADE)가 지워지지 않는다. */
    @Upsert
    suspend fun upsert(rows: List<MediaEntity>)

    @Query("DELETE FROM media WHERE id IN (:ids)")
    suspend fun deleteIds(ids: List<Long>)

    @Query("SELECT id FROM media WHERE volume_name = :volume")
    suspend fun idsIn(volume: String): List<Long>

    @Query("SELECT id, is_trashed, date_modified, size_bytes, lat_e7, lon_e7, motion_kind, motion_offset, motion_length FROM media WHERE id IN (:ids)")
    suspend fun stamps(ids: List<Long>): List<MediaStamp>

    /** 값이 실제로 바뀌는 행만 쓴다(같은 값이면 쓰기·무효화 없음). 바뀐 행 수. */
    @Query("UPDATE media SET volume_present = :present WHERE volume_name = :volume AND volume_present != :present")
    suspend fun setVolumePresent(volume: String, present: Boolean): Int

    /** 아직 보이는(volume_present=1) 행. 볼륨이 사라졌을 때 처음 한 번만 removed 로 알리기 위해 쓴다. */
    @Query("SELECT id FROM media WHERE volume_name = :volume AND volume_present = 1")
    suspend fun presentIdsIn(volume: String): List<Long>

    @Query("SELECT DISTINCT volume_name FROM media")
    suspend fun volumes(): List<String>

    @Query("SELECT id, sort_key, day_key FROM media")
    suspend fun allSortKeys(): List<SortPosition>

    @Query("UPDATE media SET day_key = :dayKey, month_key = :dayKey / 100 WHERE id = :id")
    suspend fun setDayKey(id: Long, dayKey: Int)

    @Transaction
    suspend fun setDayKeys(changes: List<Pair<Long, Int>>) {
        for ((id, day) in changes) setDayKey(id, day)
    }

    @Query("UPDATE media SET is_favorite = :favorite WHERE id IN (:ids)")
    suspend fun setFavorite(ids: List<Long>, favorite: Boolean)

    /** 원본 EXIF 위치(E7). 동기화 upsert 는 내용이 같으면 이 값을 지킨다. */
    @Query("UPDATE media SET lat_e7 = :latE7, lon_e7 = :lonE7 WHERE id = :id")
    suspend fun setLocation(id: Long, latE7: Int?, lonE7: Int?)

    @Query("UPDATE media SET motion_kind = :kind, motion_offset = :offset, motion_length = :length WHERE id = :id")
    suspend fun setMotion(id: Long, kind: Int, offset: Long?, length: Long?)

    @Query("SELECT id, media_type FROM media WHERE motion_kind IS NULL AND media_type = 1 AND (mime = 'image/jpeg' OR mime = 'image/heic' OR mime = 'image/heif') ORDER BY sort_key DESC LIMIT :limit")
    suspend fun motionUnchecked(limit: Int): List<IdType>

    @Query("UPDATE media SET motion_kind = 0 WHERE motion_kind IS NULL AND NOT (media_type = 1 AND (mime = 'image/jpeg' OR mime = 'image/heic' OR mime = 'image/heif'))")
    suspend fun markMotionNotApplicable()

    // ---- 동기화 기준 ----

    @Query("SELECT * FROM sync_state")
    suspend fun syncStates(): List<SyncStateEntity>

    @Upsert
    suspend fun putSyncState(state: SyncStateEntity)

    @Query("DELETE FROM sync_state")
    suspend fun clearSyncStates()

    // ---- 읽기 ----

    @Query("SELECT * FROM media WHERE id = :id")
    suspend fun byId(id: Long): MediaEntity?

    @Query("SELECT * FROM media WHERE id IN (:ids)")
    suspend fun byIds(ids: List<Long>): List<MediaEntity>

    @Query("UPDATE media SET is_trashed = :trashed WHERE id IN (:ids)")
    suspend fun setTrashed(ids: List<Long>, trashed: Boolean)

    @Query("SELECT * FROM media WHERE is_trashed = 1 AND volume_present = 1 ORDER BY date_expires ASC, id ASC LIMIT :limit OFFSET :offset")
    suspend fun trashed(limit: Int, offset: Int): List<MediaEntity>

    /** 있는 사진만 센다(없는 id 는 건너뜀). 크기 모름(<0)은 0. */
    @Query("SELECT COUNT(*) AS count, COALESCE(SUM(MAX(size_bytes, 0)), 0) AS bytes FROM media WHERE id IN (:ids)")
    suspend fun sizeOf(ids: List<Long>): CountBytes

    @Query("SELECT COUNT(*) AS count, COALESCE(SUM(size_bytes), 0) AS bytes FROM media WHERE is_trashed = 1 AND volume_present = 1")
    fun observeTrashSummary(): Flow<CountBytes>

    @Query("SELECT COUNT(*) AS count, COALESCE(SUM(size_bytes), 0) AS bytes FROM media WHERE is_trashed = 1 AND volume_present = 1")
    suspend fun trashSummary(): CountBytes

    @Query("SELECT COUNT(*) FROM media WHERE is_trashed = 1 AND volume_present = 1")
    suspend fun trashedCount(): Int

    @Query("SELECT id FROM media WHERE media_sig = :sig AND volume_present = 1 LIMIT 1")
    suspend fun idBySig(sig: String): Long?

    @Query("SELECT COUNT(*) FROM media WHERE volume_present = 1 AND is_trashed = 0")
    suspend fun count(): Int

    @RawQuery(observedEntities = [MediaEntity::class])
    suspend fun dayCounts(query: RoomRawQuery): List<DayCount>

    @RawQuery(observedEntities = [MediaEntity::class])
    suspend fun rows(query: RoomRawQuery): List<MediaRow>

    @RawQuery(observedEntities = [MediaEntity::class])
    suspend fun ids(query: RoomRawQuery): List<IdType>

    /** 지우기 경고(S2-12): 사진이 든 내 앨범·보호 앨범(물질화 항목). 내 앨범 먼저, 이름순. */
    @Query(
        "SELECT ai.media_id AS media_id, a.id AS album_id, a.name AS name, a.is_protected AS is_protected FROM album_item ai " +
            "JOIN album a ON a.id = ai.album_id WHERE ai.media_id IN (:ids) AND (a.type = 1 OR a.is_protected = 1) ORDER BY a.type, a.name, a.id",
    )
    suspend fun warnedAlbums(ids: List<Long>): List<WarnedAlbumRow>

    /** 지우기 경고(S2-12): 보호 폴더에 든 사진과 그 폴더. */
    @Query(
        "SELECT m.id AS media_id, m.bucket_id AS album_id, COALESCE(m.bucket_name, '') AS name, 1 AS is_protected FROM media m " +
            "JOIN folder_attr fa ON fa.bucket_id = m.bucket_id WHERE fa.is_protected = 1 AND m.id IN (:ids)",
    )
    suspend fun protectedFolders(ids: List<Long>): List<WarnedAlbumRow>

    /**
     * RAW+JPEG 짝 후보(2B-18): [ids] 사진과 같은 볼륨·폴더에서 촬영 시각이 1초 안인 다른 사진(휴지통·빠진 볼륨 제외).
     * 이름·형식 판정은 호출자(RawPairs)가 한다.
     */
    @Query(
        "SELECT a.id AS media_id, b.id AS pair_id, b.media_type AS pair_type, b.display_name AS pair_name, b.mime AS pair_mime, " +
            "b.date_taken AS pair_taken FROM media a JOIN media b ON b.bucket_id = a.bucket_id AND b.volume_name = a.volume_name " +
            "AND b.id != a.id AND b.date_taken BETWEEN a.date_taken - 999 AND a.date_taken + 999 " +
            "WHERE a.id IN (:ids) AND a.media_type = 1 AND b.media_type = 1 AND a.date_taken IS NOT NULL AND a.bucket_id IS NOT NULL " +
            "AND b.is_trashed = 0 AND b.volume_present = 1",
    )
    suspend fun rawPairCandidates(ids: List<Long>): List<RawPairRow>

    /** [rawPairCandidates] 의 지우려는 쪽. */
    @Query("SELECT id AS media_id, display_name AS name, mime, date_taken AS taken FROM media WHERE id IN (:ids) AND media_type = 1")
    suspend fun pairKeys(ids: List<Long>): List<PairKeyRow>

    @RawQuery(observedEntities = [MediaEntity::class])
    suspend fun countOf(query: RoomRawQuery): Int

    @RawQuery(observedEntities = [MediaEntity::class])
    suspend fun folders(query: RoomRawQuery): List<FolderRow>

    @RawQuery(observedEntities = [MediaEntity::class])
    suspend fun appCounts(query: RoomRawQuery): List<AppCount>

    @RawQuery(observedEntities = [MediaEntity::class])
    suspend fun position(query: RoomRawQuery): SortPosition?
}

data class AppCount(val app: String, val count: Int)

data class CountBytes(val count: Int, val bytes: Long)

data class IdType(val id: Long, @ColumnInfo(name = "media_type") val mediaType: Int)

data class RawPairRow(
    @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(name = "pair_id") val pairId: Long,
    @ColumnInfo(name = "pair_type") val pairType: Int,
    @ColumnInfo(name = "pair_name") val pairName: String?,
    @ColumnInfo(name = "pair_mime") val pairMime: String?,
    @ColumnInfo(name = "pair_taken") val pairTaken: Long?,
)

data class PairKeyRow(
    @ColumnInfo(name = "media_id") val mediaId: Long,
    val name: String?,
    val mime: String?,
    val taken: Long?,
)

/** [MediaDao.warnedAlbums]·[MediaDao.protectedFolders] 한 줄(폴더면 album_id = bucket_id). */
data class WarnedAlbumRow(
    @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(name = "album_id") val albumId: Long,
    val name: String,
    @ColumnInfo(name = "is_protected") val isProtected: Boolean,
)
