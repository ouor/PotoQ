package app.potoq.core.data.album

import app.potoq.core.common.time.Clock
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.media.MediaDao
import app.potoq.core.database.media.MediaFilterSql
import app.potoq.core.database.media.rawQuery
import app.potoq.core.database.user.AlbumDao
import app.potoq.core.database.user.AlbumItemEntity
import app.potoq.core.database.user.AlbumOrigins
import app.potoq.core.database.user.AlbumTypes
import app.potoq.core.database.write
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 자동 앨범 물질화(ARCHITECTURE 4.2). 분석·검색 쪽(코어 A·C)이 "지금 이 앨범 조건에 맞는 사진"을 넘기면
 * `album_item(origin=AUTO)` 를 그 집합으로 맞춘다. 사용자가 뺀 사진(album_exclusion)은 넣지 않고,
 * 사용자가 직접 넣은 항목(origin=USER)은 건드리지 않는다.
 */
@Singleton
class AutoAlbumWriter @Inject constructor(
    private val db: PotoqDatabase,
    private val albums: AlbumDao,
    private val media: MediaDao,
    private val clock: Clock,
) {
    /** SMART 앨범: 검색 결과 [matching] 으로 자동 항목을 맞춘다. 반환 = 새로 들어간 수. */
    suspend fun materialize(albumId: Long, matching: Collection<Long>): Int = db.write {
        val excluded = albums.exclusionIds(albumId).toHashSet()
        val current = albums.itemIds(albumId).toHashSet()
        val target = matching.filterNot { it in excluded }.toHashSet()
        val autoNow = media.ids(rawQuery("SELECT media_id AS id, 0 AS media_type FROM album_item WHERE album_id = ? AND origin = ${AlbumOrigins.AUTO}", listOf(albumId)))
            .map { it.id }
        val stale = autoNow.filterNot { it in target }
        if (stale.isNotEmpty()) stale.chunked(900).forEach { albums.deleteItems(albumId, it) }
        val fresh = target.filterNot { it in current }
        val sigs = fresh.chunked(900).flatMap { media.byIds(it) }.associate { it.id to it.mediaSig }
        val now = clock.nowMs()
        albums.insertItems(fresh.filter { it in sigs }.map { AlbumItemEntity(albumId, it, sigs[it], now, AlbumOrigins.AUTO) })
        fresh.size
    }

    /**
     * PLACE 앨범: `query_json` = "latE7,lonE7,radiusM". 위치가 그 반경 안인 사진을 자동 항목으로(A-06 "이후 그 장소 사진이 자동 추가").
     * 위치는 분석 단계가 `media.lat_e7/lon_e7` 에 채운다. 전체 PLACE 앨범을 다시 계산한다.
     */
    suspend fun materializePlaces(): Int {
        var added = 0
        for (a in albums.byType(AlbumTypes.PLACE)) {
            val (lat, lon, radius) = PlaceQuery.parse(a.queryJson) ?: continue
            val inside = media.placeMembers(lat, lon, radius).map { it.id }
            added += materialize(a.id, inside)
        }
        return added
    }
}

/** 장소 묶음 사진 한 장(최신순). */
data class PlaceMember(val id: Long, val mediaType: Int, val takenMs: Long, val dayKey: Int)

/** 중심·반경 안의 보이는 사진(장소 앨범 물질화·장소 제안 공용 규칙), 최신순. */
suspend fun MediaDao.placeMembers(latE7: Int, lonE7: Int, radiusM: Int): List<PlaceMember> {
    val box = PlaceQuery.boundingBox(latE7, lonE7, radiusM)
    val ids = ids(
        rawQuery(
            "SELECT m.id AS id, m.media_type AS media_type FROM media m WHERE ${MediaFilterSql.VISIBLE} " +
                "AND m.lat_e7 BETWEEN ? AND ? AND m.lon_e7 BETWEEN ? AND ? ORDER BY m.sort_key DESC",
            listOf(box[0], box[1], box[2], box[3]),
        ),
    ).map { it.id }
    val byId = ids.chunked(900).flatMap { byIds(it) }.associateBy { it.id }
    return ids.mapNotNull { byId[it] }
        .filter { PlaceQuery.distanceM(latE7, lonE7, it.latE7!!, it.lonE7!!) <= radiusM }
        .map { PlaceMember(it.id, it.mediaType, it.sortKey, it.dayKey) }
}

/** 장소 앨범 질의(중심·반경). 저장 형식 "latE7,lonE7,radiusM". */
object PlaceQuery {
    fun encode(latE7: Int, lonE7: Int, radiusM: Int) = "$latE7,$lonE7,$radiusM"

    fun parse(text: String?): Triple<Int, Int, Int>? {
        val parts = text?.split(',')?.mapNotNull { it.trim().toIntOrNull() } ?: return null
        return if (parts.size == 3) Triple(parts[0], parts[1], parts[2]) else null
    }

    /** [minLat, maxLat, minLon, maxLon] (E7). */
    fun boundingBox(latE7: Int, lonE7: Int, radiusM: Int): IntArray {
        val dLat = radiusM / 111_320.0
        val dLon = radiusM / (111_320.0 * Math.cos(Math.toRadians(latE7 / 1e7)).coerceAtLeast(0.01))
        return intArrayOf(latE7 - (dLat * 1e7).toInt(), latE7 + (dLat * 1e7).toInt(), lonE7 - (dLon * 1e7).toInt(), lonE7 + (dLon * 1e7).toInt())
    }

    /** 대권 거리(m). */
    fun distanceM(lat1E7: Int, lon1E7: Int, lat2E7: Int, lon2E7: Int): Double {
        val r = 6_371_000.0
        val p1 = Math.toRadians(lat1E7 / 1e7)
        val p2 = Math.toRadians(lat2E7 / 1e7)
        val dp = p2 - p1
        val dl = Math.toRadians((lon2E7 - lon1E7) / 1e7)
        val h = Math.sin(dp / 2).let { it * it } + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2).let { it * it }
        return 2 * r * Math.asin(Math.sqrt(h))
    }
}
