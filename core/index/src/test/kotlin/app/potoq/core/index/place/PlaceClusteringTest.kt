package app.potoq.core.index.place

import app.potoq.core.index.place.PlaceClustering.Existing
import app.potoq.core.index.place.PlaceClustering.Point
import com.google.common.truth.Truth.assertThat
import kotlin.random.Random
import org.junit.Test

class PlaceClusteringTest {
    // 서울 시청 근처(가짜 좌표 계산용 기준)
    private val baseLat = 375_665_000
    private val baseLon = 1_269_780_000
    private val mPerE7Lat = 111_320.0 / 1e7

    private fun around(seed: Int, n: Int, dLatM: Double, dLonM: Double, spreadM: Double, t0: Long, idBase: Long): List<Point> {
        val r = Random(seed)
        val cosLat = Math.cos(Math.toRadians(baseLat / 1e7))
        return List(n) { i ->
            val y = dLatM + (r.nextDouble() - 0.5) * 2 * spreadM
            val x = dLonM + (r.nextDouble() - 0.5) * 2 * spreadM
            Point(idBase + i, baseLat + (y / mPerE7Lat).toInt(), baseLon + (x / (mPerE7Lat * cosLat)).toInt(), t0 + i * 60_000L)
        }
    }

    @Test fun separatesTwoSitesAndKeepsPeriods() {
        val a = around(1, 80, 0.0, 0.0, 40.0, 1_000_000L, 0)
        val b = around(2, 60, 2_000.0, 0.0, 40.0, 50_000_000L, 1_000)
        val noise = around(3, 3, 10_000.0, 10_000.0, 10.0, 0L, 5_000)
        val out = PlaceClustering.cluster((b + noise + a).shuffled(Random(9)))
        assertThat(out.map { it.count }).containsExactly(80, 60).inOrder()
        assertThat(out[0].startMs).isEqualTo(1_000_000L)
        assertThat(out[1].endMs).isEqualTo(50_000_000L + 59 * 60_000L)
        assertThat(PlaceClustering.distanceM(out[0].latE7, out[0].lonE7, baseLat, baseLon)).isLessThan(20.0)
    }

    @Test fun deterministicAndIgnoresZeroIsland() {
        val pts = around(4, 30, 0.0, 0.0, 60.0, 0L, 0) + List(10) { Point(900L + it, 0, 0, it.toLong()) }
        val first = PlaceClustering.cluster(pts)
        assertThat(PlaceClustering.cluster(pts.reversed())).isEqualTo(first)
        assertThat(first.sumOf { it.count }).isEqualTo(30)
    }

    @Test fun reconcileKeepsIdsAndDecisions() {
        val fresh = PlaceClustering.cluster(around(5, 70, 0.0, 0.0, 30.0, 0L, 0) + around(6, 20, 3_000.0, 0.0, 30.0, 0L, 500))
        val big = fresh[0]
        val small = fresh[1]
        val old = listOf(
            Existing(7, big.latE7 + 200, big.lonE7, 60, PlaceClustering.STATE_LATER, null), // 사진이 늘어 NEW 로
            Existing(8, small.latE7, small.lonE7 + 100, 20, PlaceClustering.STATE_LATER, null), // 그대로 → LATER 유지
            Existing(9, baseLat - 900_000, baseLon, 55, PlaceClustering.STATE_DISMISSED, null), // 짝 없음, 결정 남김
            Existing(10, baseLat + 900_000, baseLon, 12, PlaceClustering.STATE_NEW, null), // 짝 없음, 지움
        )
        val plan = PlaceClustering.reconcile(fresh, old)
        assertThat(plan.upsert.map { it.id to it.state }).containsExactly(7L to PlaceClustering.STATE_NEW, 8L to PlaceClustering.STATE_LATER)
        assertThat(plan.delete).containsExactly(10L)
        val again = PlaceClustering.reconcile(fresh, listOf(Existing(3, big.latE7, big.lonE7, 70, PlaceClustering.STATE_ACCEPTED, 44)))
        assertThat(again.upsert.first { it.id == 3L }.albumId).isEqualTo(44L)
        assertThat(again.upsert.count { it.id == 0L }).isEqualTo(1)
    }
}
