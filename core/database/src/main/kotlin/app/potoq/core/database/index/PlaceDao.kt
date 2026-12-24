package app.potoq.core.database.index

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * 장소 묶음(`place_cluster`)과 위치 읽기(`media_features.geo_*` → `media.lat_e7/lon_e7`). 소유: 코어 A.
 *
 * 코어 B 의 PlaceRepository 가 쓰는 것: [observeClusters], [cluster], [setState], [accept].
 * 묶음 사진 = 중심·반경 안의 보이는 사진(`PlaceQuery` 와 같은 규칙). 분석 단계가 [replaceClusters] 로 다시 쓴다.
 */
@Dao
interface PlaceDao {
    // ---- 위치 읽기 ----

    /** 위치를 아직 못 읽은(또는 [ver] 보다 옛 판) 보이는 이미지. 최근 것부터. */
    @Query(
        "SELECT m.id FROM media m LEFT JOIN media_features f ON f.media_id = m.id " +
            "WHERE m.media_type = 1 AND m.volume_present = 1 AND m.is_trashed = 0 AND (f.geo_ver IS NULL OR f.geo_ver < :ver) " +
            "ORDER BY m.sort_key DESC LIMIT :limit",
    )
    suspend fun pendingGeo(ver: Int, limit: Int): List<Long>

    @Query("INSERT OR IGNORE INTO media_features(media_id) VALUES (:mediaId)")
    suspend fun ensureFeatures(mediaId: Long)

    @Query("UPDATE media_features SET geo_ver = :ver, geo_lat_e7 = :latE7, geo_lon_e7 = :lonE7 WHERE media_id = :mediaId")
    suspend fun setGeoRaw(mediaId: Long, ver: Int, latE7: Int?, lonE7: Int?)

    @Query("UPDATE media SET lat_e7 = :latE7, lon_e7 = :lonE7 WHERE id = :mediaId")
    suspend fun setMediaGeo(mediaId: Long, latE7: Int?, lonE7: Int?)

    @Transaction
    suspend fun setGeo(rows: List<GeoRow>, ver: Int) {
        for (r in rows) {
            ensureFeatures(r.mediaId)
            setGeoRaw(r.mediaId, ver, r.latE7, r.lonE7)
            setMediaGeo(r.mediaId, r.latE7, r.lonE7)
        }
    }

    /** 미러 동기화로 비워진 `media.lat_e7/lon_e7` 를 읽어 둔 값으로 되살린다. 되살린 행 수. */
    @Query(
        "UPDATE media SET " +
            "lat_e7 = (SELECT f.geo_lat_e7 FROM media_features f WHERE f.media_id = media.id), " +
            "lon_e7 = (SELECT f.geo_lon_e7 FROM media_features f WHERE f.media_id = media.id) " +
            "WHERE lat_e7 IS NULL AND id IN (SELECT media_id FROM media_features WHERE geo_lat_e7 IS NOT NULL)",
    )
    suspend fun restoreMediaGeo(): Int

    /** 위치 있는 보이는 사진(묶기 입력). */
    @Query("SELECT m.id AS media_id, m.lat_e7, m.lon_e7, m.sort_key FROM media m WHERE m.volume_present = 1 AND m.is_trashed = 0 AND m.lat_e7 IS NOT NULL AND m.lon_e7 IS NOT NULL")
    suspend fun locatedPoints(): List<GeoPointRow>

    // ---- place_cluster ----

    @Query("SELECT * FROM place_cluster ORDER BY count DESC, id")
    fun observeClusters(): Flow<List<PlaceClusterEntity>>

    @Query("SELECT * FROM place_cluster")
    suspend fun clusters(): List<PlaceClusterEntity>

    @Query("SELECT * FROM place_cluster WHERE id = :id")
    suspend fun cluster(id: Long): PlaceClusterEntity?

    /** "다시 보지 않기"([PlaceStates.DISMISSED]) / "나중에"([PlaceStates.LATER]). */
    @Query("UPDATE place_cluster SET state = :state WHERE id = :id")
    suspend fun setState(id: Long, state: Int)

    /** 이름 붙여 장소 앨범이 되었을 때. */
    @Query("UPDATE place_cluster SET state = ${PlaceStates.ACCEPTED}, album_id = :albumId WHERE id = :id")
    suspend fun accept(id: Long, albumId: Long)

    /** 장소 앨범을 지웠을 때(B): 묶음은 다시 제안될 수 있게 NEW 로. */
    @Query("UPDATE place_cluster SET state = ${PlaceStates.NEW}, album_id = NULL WHERE album_id = :albumId")
    suspend fun albumDeleted(albumId: Long)

    @Query("DELETE FROM place_cluster WHERE id IN (:ids)")
    suspend fun deleteClusters(ids: List<Long>)

    @Upsert
    suspend fun upsertClusters(rows: List<PlaceClusterEntity>)

    @Transaction
    suspend fun replaceClusters(keep: List<PlaceClusterEntity>, delete: List<Long>) {
        delete.chunked(900).forEach { deleteClusters(it) }
        upsertClusters(keep)
    }
}

data class GeoRow(val mediaId: Long, val latE7: Int?, val lonE7: Int?)

data class GeoPointRow(
    @ColumnInfo(name = "media_id") val mediaId: Long,
    @ColumnInfo(name = "lat_e7") val latE7: Int,
    @ColumnInfo(name = "lon_e7") val lonE7: Int,
    @ColumnInfo(name = "sort_key") val sortKey: Long,
)
