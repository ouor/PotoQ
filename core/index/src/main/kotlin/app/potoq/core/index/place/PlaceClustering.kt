package app.potoq.core.index.place

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 장소 묶기(A-06). 위치 있는 사진을 반경 [RADIUS_M](약 150 m) 안으로 묶는다. 지명은 쓰지 않는다.
 *
 * 1. 시간순으로 훑으며 가장 가까운 묶음 중심이 반경 안이면 넣고 중심을 평균으로 옮긴다(없으면 새 묶음).
 * 2. 모든 사진을 가장 가까운 중심(반경 안)에 다시 넣고 중심·수·기간을 다시 센다.
 * 3. [MIN_COUNT] 보다 작은 묶음은 버린다(제안 기준 50장은 저장소가 고른다).
 *
 * 격자(한 칸 = 반경) 이웃 9칸만 보므로 n 에 비례한다. 같은 입력이면 같은 결과.
 */
object PlaceClustering {
    const val RADIUS_M = 150
    const val MIN_COUNT = 5
    private const val M_PER_DEG = 111_320.0

    // PlaceStates(core:database) 와 같은 값. core:index 는 DB 를 모른다.
    const val STATE_NEW = 0
    const val STATE_DISMISSED = 1
    const val STATE_ACCEPTED = 2
    const val STATE_LATER = 3

    data class Point(val mediaId: Long, val latE7: Int, val lonE7: Int, val timeMs: Long)

    data class Cluster(val latE7: Int, val lonE7: Int, val count: Int, val startMs: Long, val endMs: Long)

    /** 이전 계산의 묶음(DB 행). */
    data class Existing(val id: Long, val latE7: Int, val lonE7: Int, val count: Int, val state: Int, val albumId: Long?)

    /** [id] 0 = 새 묶음. */
    data class Planned(val id: Long, val cluster: Cluster, val state: Int, val albumId: Long?)

    data class Plan(val upsert: List<Planned>, val delete: List<Long>)

    /** 두 점 거리(m, 짧은 거리용 평면 근사). */
    fun distanceM(latE7a: Double, lonE7a: Double, latE7b: Double, lonE7b: Double): Double {
        val lat = (latE7a + latE7b) / 2.0 / 1e7
        val dy = (latE7a - latE7b) / 1e7 * M_PER_DEG
        val dx = (lonE7a - lonE7b) / 1e7 * M_PER_DEG * cos(Math.toRadians(lat))
        return sqrt(dx * dx + dy * dy)
    }

    fun distanceM(latE7a: Int, lonE7a: Int, latE7b: Int, lonE7b: Int): Double =
        distanceM(latE7a.toDouble(), lonE7a.toDouble(), latE7b.toDouble(), lonE7b.toDouble())

    fun cluster(points: List<Point>, radiusM: Int = RADIUS_M, minCount: Int = MIN_COUNT): List<Cluster> {
        val pts = points.filter { valid(it.latE7, it.lonE7) }.sortedWith(compareBy({ it.timeMs }, { it.mediaId }))
        if (pts.isEmpty()) return emptyList()
        val r = radiusM.toDouble()
        val grid = Grid(r)
        val lat = ArrayList<Double>()
        val lon = ArrayList<Double>()
        val n = ArrayList<Int>()

        // 1. 앞에서부터 이끄는 묶기
        for (p in pts) {
            val pl = p.latE7.toDouble()
            val po = p.lonE7.toDouble()
            val near = grid.nearest(pl, po, lat, lon, r)
            if (near < 0) {
                lat += pl; lon += po; n += 1
                grid.add(lat.size - 1, pl, po)
            } else {
                val oldLat = lat[near]
                val oldLon = lon[near]
                val k = n[near] + 1
                lat[near] = oldLat + (pl - oldLat) / k
                lon[near] = oldLon + (po - oldLon) / k
                n[near] = k
                grid.move(near, oldLat, oldLon, lat[near], lon[near])
            }
        }

        // 2. 다시 넣기
        val count = IntArray(lat.size)
        val sumLat = DoubleArray(lat.size)
        val sumLon = DoubleArray(lat.size)
        val start = LongArray(lat.size) { Long.MAX_VALUE }
        val end = LongArray(lat.size) { Long.MIN_VALUE }
        for (p in pts) {
            val c = grid.nearest(p.latE7.toDouble(), p.lonE7.toDouble(), lat, lon, r)
            if (c < 0) continue
            count[c]++
            sumLat[c] += p.latE7.toDouble()
            sumLon[c] += p.lonE7.toDouble()
            if (p.timeMs < start[c]) start[c] = p.timeMs
            if (p.timeMs > end[c]) end[c] = p.timeMs
        }
        return lat.indices.filter { count[it] >= minCount }
            .map { Cluster((sumLat[it] / count[it]).roundToInt(), (sumLon[it] / count[it]).roundToInt(), count[it], start[it], end[it]) }
            .sortedWith(compareByDescending<Cluster> { it.count }.thenBy { it.startMs })
    }

    /**
     * 이전 묶음과 잇기. 새 묶음 중심에서 반경 안의 가장 가까운 이전 묶음의 id·상태·앨범을 이어 받는다(큰 묶음부터 고른다).
     * LATER 는 사진 수가 늘었을 때만 NEW 로 돌아온다. 짝이 없는 이전 묶음은 DISMISSED·ACCEPTED 면 남기고(결정을 잊지 않게), 아니면 지운다.
     */
    fun reconcile(fresh: List<Cluster>, old: List<Existing>, radiusM: Int = RADIUS_M): Plan {
        val used = HashSet<Long>()
        val planned = fresh.sortedByDescending { it.count }.map { c ->
            val match = old.asSequence().filter { it.id !in used }
                .map { it to distanceM(c.latE7, c.lonE7, it.latE7, it.lonE7) }
                .filter { it.second <= radiusM }
                .minWithOrNull(compareBy<Pair<Existing, Double>> { it.second }.thenBy { it.first.id })?.first
            if (match == null) {
                Planned(0, c, STATE_NEW, null)
            } else {
                used += match.id
                val state = if (match.state == STATE_LATER && c.count > match.count) STATE_NEW else match.state
                Planned(match.id, c, state, match.albumId)
            }
        }
        val delete = old.filter { it.id !in used && it.state != STATE_DISMISSED && it.state != STATE_ACCEPTED }.map { it.id }
        return Plan(planned, delete)
    }

    private fun valid(latE7: Int, lonE7: Int): Boolean =
        abs(latE7) <= 900_000_000 && abs(lonE7) <= 1_800_000_000 && !(latE7 == 0 && lonE7 == 0)

    /** 중심 격자. 한 칸 = 반경(m). 경도 칸 폭은 위도에 맞춰 줄인다. */
    private class Grid(private val cellM: Double) {
        private val cells = HashMap<Long, MutableList<Int>>()

        private fun cy(latE7: Double) = floor(latE7 / 1e7 * M_PER_DEG / cellM).toInt()
        private fun cx(latE7: Double, lonE7: Double) =
            floor(lonE7 / 1e7 * M_PER_DEG * cos(Math.toRadians(latE7 / 1e7)).coerceAtLeast(0.01) / cellM).toInt()
        private fun key(y: Int, x: Int) = (y.toLong() shl 32) or (x.toLong() and 0xffffffffL)

        fun add(i: Int, latE7: Double, lonE7: Double) {
            cells.getOrPut(key(cy(latE7), cx(latE7, lonE7))) { ArrayList(2) } += i
        }

        fun move(i: Int, oldLat: Double, oldLon: Double, newLat: Double, newLon: Double) {
            val a = key(cy(oldLat), cx(oldLat, oldLon))
            val b = key(cy(newLat), cx(newLat, newLon))
            if (a == b) return
            cells[a]?.remove(i)
            cells.getOrPut(b) { ArrayList(2) } += i
        }

        fun nearest(latE7: Double, lonE7: Double, lat: List<Double>, lon: List<Double>, radiusM: Double): Int {
            val y = cy(latE7)
            val x = cx(latE7, lonE7)
            var best = -1
            var bestD = Double.MAX_VALUE
            for (dy in -1..1) for (dx in -1..1) {
                val list = cells[key(y + dy, x + dx)] ?: continue
                for (i in list) {
                    val d = distanceM(latE7, lonE7, lat[i], lon[i])
                    if (d <= radiusM && (d < bestD || (d == bestD && i < best))) { bestD = d; best = i }
                }
            }
            return best
        }
    }
}
