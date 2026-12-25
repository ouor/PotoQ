package app.potoq.core.data.album

import app.potoq.core.common.time.Clock
import app.potoq.core.data.library.libraryChanges
import app.potoq.core.data.library.refOf
import app.potoq.core.data.library.toItem
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.index.PlaceClusterEntity
import app.potoq.core.database.index.PlaceDao
import app.potoq.core.database.index.PlaceStates
import app.potoq.core.database.media.MediaDao
import app.potoq.core.database.media.MediaFilterSql
import app.potoq.core.database.media.rawQuery
import app.potoq.core.database.user.AlbumDao
import app.potoq.core.database.user.AlbumEntity
import app.potoq.core.database.user.AlbumItemEntity
import app.potoq.core.database.user.AlbumOrigins
import app.potoq.core.database.user.AlbumTypes
import app.potoq.core.database.write
import app.potoq.core.domain.PlaceRepository
import app.potoq.core.model.MediaItem
import app.potoq.core.model.MediaRef
import app.potoq.core.model.PlaceSuggestion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * 장소 앨범 제안(A-06, SC-09). 묶음 계산은 코어 A(`place_cluster`), 여기는 보여 주기·받아들이기·거절.
 * - 제안 조건: 상태 NEW, 사진 50장 이상(라이브러리가 1,000장 미만이면 5장 이상 — Fake 와 같은 규칙).
 * - 묶음 사진 = 중심·반경 안의 보이는 사진([placeMembers], 장소 앨범 물질화와 같은 규칙).
 * - 시간 근접 후보 = 위치 없는 보이는 사진 중 묶음 사진과 같은 날 30분 이내(자동으로 넣지 않음, 판정 A6).
 */
@Singleton
class RealPlaceRepository @Inject constructor(
    private val db: PotoqDatabase,
    private val media: MediaDao,
    private val albums: AlbumDao,
    private val places: PlaceDao,
    private val writer: AutoAlbumWriter,
    private val clock: Clock,
) : PlaceRepository {

    override fun suggestions(): Flow<List<PlaceSuggestion>> =
        combine(places.observeClusters(), db.libraryChanges()) { clusters, _ -> clusters }
            .map { build(it) }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)

    private suspend fun build(clusters: List<PlaceClusterEntity>): List<PlaceSuggestion> {
        val fresh = clusters.filter { it.state == PlaceStates.NEW }
        if (fresh.isEmpty()) return emptyList()
        val total = media.countOf(rawQuery("SELECT COUNT(*) FROM media m WHERE ${MediaFilterSql.VISIBLE}", emptyList()))
        val min = PlaceRules.minCount(total)
        return fresh.mapNotNull { c ->
            val members = media.placeMembers(c.latE7, c.lonE7, c.radiusM)
            if (members.size < min) return@mapNotNull null
            PlaceSuggestion(
                id = c.id,
                count = members.size,
                startMs = members.minOf { it.takenMs },
                endMs = members.maxOf { it.takenMs },
                previews = members.take(PREVIEWS).map { refOf(it.id, it.mediaType) },
                nearbyCandidates = nearby(members),
            )
        }
    }

    /** 위치 없는 사진 중 묶음 사진과 같은 날·30분 이내. 최신순 최대 [MAX_NEARBY]. */
    private suspend fun nearby(members: List<PlaceMember>): List<MediaItem> {
        val byDay = members.groupBy { it.dayKey }
        val out = ArrayList<MediaItem>()
        for (days in byDay.keys.sortedDescending().chunked(200)) {
            val placeholders = days.joinToString(",") { "?" }
            val ids = media.ids(
                rawQuery(
                    "SELECT m.id AS id, m.media_type AS media_type FROM media m WHERE ${MediaFilterSql.VISIBLE} " +
                        "AND m.lat_e7 IS NULL AND m.day_key IN ($placeholders) ORDER BY m.sort_key DESC",
                    days,
                ),
            ).map { it.id }
            val rows = ids.chunked(900).flatMap { media.byIds(it) }.sortedByDescending { it.sortKey }
            for (r in rows) {
                val near = byDay[r.dayKey].orEmpty().any { abs(it.takenMs - r.sortKey) <= NEAR_MS }
                if (near) out += r.toItem(isSent = false)
                if (out.size >= MAX_NEARBY) return out
            }
        }
        return out
    }

    override suspend fun accept(id: Long, name: String, extraRefs: Collection<MediaRef>): Long {
        require(name.isNotBlank()) { "album name is blank" }
        return withContext(Dispatchers.IO) {
            val c = requireNotNull(places.cluster(id)) { "no place cluster $id" }
            val now = clock.nowMs()
            val albumId = db.write {
                val albumId = albums.insert(
                    AlbumEntity(
                        type = AlbumTypes.PLACE, name = name.trim(), createdAt = now, updatedAt = now,
                        queryJson = PlaceQuery.encode(c.latE7, c.lonE7, c.radiusM),
                    ),
                )
                // 사용자가 체크한 시간 근접 후보는 사용자 항목(USER): 다시 채울 때도 남는다.
                val sigs = extraRefs.map { it.id }.chunked(900).flatMap { media.byIds(it) }.associate { it.id to it.mediaSig }
                albums.insertItems(extraRefs.filter { it.id in sigs }.map { AlbumItemEntity(albumId, it.id, sigs[it.id], now, AlbumOrigins.USER) })
                places.accept(id, albumId)
                albumId
            }
            writer.materialize(albumId, media.placeMembers(c.latE7, c.lonE7, c.radiusM).map { it.id })
            albumId
        }
    }

    override suspend fun dismiss(id: Long, forever: Boolean) = withContext(Dispatchers.IO) {
        places.setState(id, if (forever) PlaceStates.DISMISSED else PlaceStates.LATER)
    }

    private companion object {
        const val PREVIEWS = 6
        const val MAX_NEARBY = 12
        const val NEAR_MS = 30 * 60_000L
    }
}

/** 장소 제안 기준(A-06): 50장 이상, 라이브러리가 1,000장 미만이면 5장 이상. */
internal object PlaceRules {
    fun minCount(visibleTotal: Int): Int = if (visibleTotal < 1_000) 5 else 50
}
