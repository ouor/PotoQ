package app.potoq.core.analysis.stage

import app.potoq.core.analysis.api.PostBatchStage
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.database.index.GeoRow
import app.potoq.core.database.index.PlaceClusterEntity
import app.potoq.core.database.index.PlaceDao
import app.potoq.core.index.place.PlaceClustering
import app.potoq.core.media.boundary.DecodeFailure
import app.potoq.core.media.boundary.DecodeResult
import app.potoq.core.media.boundary.MediaDecoder
import app.potoq.core.media.store.MediaAccess
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import javax.inject.Inject

/**
 * 배치 뒤 장소 묶음 갱신(A-06).
 * 1. 위치를 아직 안 읽은 이미지를 한 번에 [GEO_BATCH] 장까지 원본 EXIF 에서 읽는다(ACCESS_MEDIA_LOCATION 이 있을 때만).
 *    읽은 값은 `media_features.geo_*` 와 `media.lat_e7/lon_e7` 에 쓴다. 위치 없음도 "읽음"으로 남긴다.
 * 2. 미러 동기화로 비워진 `media.lat_e7/lon_e7` 를 되살린다.
 * 3. 위치 있는 보이는 사진 전체를 묶고([PlaceClustering]) 이전 묶음과 이어 `place_cluster` 를 다시 쓴다(바뀐 것이 있을 때만).
 */
class PlaceClusterStage(
    private val dao: PlaceDao,
    private val decoder: MediaDecoder,
    private val hasLocationAccess: () -> Boolean,
) : PostBatchStage {
    @Inject constructor(dao: PlaceDao, decoder: MediaDecoder, access: MediaAccess) : this(dao, decoder, access::hasLocationAccess)

    override val name = "place-clusters"

    override suspend fun afterBatch(changedDayKeys: Set<Int>) {
        readLocations()
        dao.restoreMediaGeo()
        recluster()
    }

    private suspend fun readLocations() {
        if (!hasLocationAccess()) return
        val pending = dao.pendingGeo(GEO_VER, GEO_BATCH)
        if (pending.isEmpty()) return
        val rows = ArrayList<GeoRow>(pending.size)
        for (id in pending) {
            when (val r = decoder.readLocation(MediaRef(id, MediaKind.IMAGE))) {
                is DecodeResult.Ok -> {
                    val p = r.value?.takeUnless { it.latE7 == 0 && it.lonE7 == 0 }
                    rows += GeoRow(id, p?.latE7, p?.lonE7)
                }
                is DecodeResult.Failed -> when {
                    r.reason == DecodeFailure.NO_PERMISSION -> break
                    r.retryable -> Unit
                    else -> rows += GeoRow(id, null, null) // 못 읽는 파일: 다시 시도하지 않는다
                }
            }
        }
        if (rows.isNotEmpty()) dao.setGeo(rows, GEO_VER)
        PotoqLog.i(TAG) { "place geo read ${rows.size}/${pending.size}, located ${rows.count { it.latE7 != null }}" }
    }

    private suspend fun recluster() {
        val points = dao.locatedPoints().map { PlaceClustering.Point(it.mediaId, it.latE7, it.lonE7, it.sortKey) }
        val old = dao.clusters()
        val plan = PlaceClustering.reconcile(
            PlaceClustering.cluster(points),
            old.map { PlaceClustering.Existing(it.id, it.latE7, it.lonE7, it.count, it.state, it.albumId) },
        )
        val rows = plan.upsert.map { p ->
            PlaceClusterEntity(p.id, p.cluster.latE7, p.cluster.lonE7, PlaceClustering.RADIUS_M, p.cluster.count, p.cluster.startMs, p.cluster.endMs, p.state, p.albumId)
        }
        val byId = old.associateBy { it.id }
        val changed = plan.delete.isNotEmpty() || rows.any { it.id == 0L || byId[it.id] != it }
        if (changed) dao.replaceClusters(rows, plan.delete)
    }

    companion object {
        private const val TAG = "Analysis"

        /** EXIF 위치 읽기 판. 읽는 방법을 바꾸면 올린다(다시 읽음). */
        const val GEO_VER = 1
        const val GEO_BATCH = 300
    }
}
