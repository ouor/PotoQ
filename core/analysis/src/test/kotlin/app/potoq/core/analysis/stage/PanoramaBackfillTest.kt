package app.potoq.core.analysis.stage

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 아키텍처 리뷰 cycle2 m3: 조각 벡터 도입은 EMBED 버전을 올리지 않고, 벡터가 하나뿐인 예전 파노라마만 embed 를 되돌린다.
 * 묶음(embed 버전)마다 한 번, 앱을 다시 켜도(표시 파일) 다시 하지 않는다.
 */
class PanoramaBackfillTest {
    private val dir = Files.createTempDirectory("pano").toFile()
    private val marker = File(dir, "index/panorama-backfill")

    @After fun cleanup() {
        dir.deleteRecursively()
    }

    private class Recorder(private val found: List<Long>) {
        val asked = ArrayList<Int>()
        val invalidated = ArrayList<List<Long>>()
        fun backfill(marker: File) = PanoramaBackfill(marker, { v -> asked += v; found }, { ids -> invalidated += ids })
    }

    @Test fun invalidatesOnlyFoundPanoramasOncePerVersion() = runBlocking {
        val r = Recorder(listOf(3L, 9L))
        val b = r.backfill(marker)
        assertEquals(2, b.runOnce(42))
        assertEquals(0, b.runOnce(42))
        assertEquals(listOf(42), r.asked)
        assertEquals(listOf(listOf(3L, 9L)), r.invalidated)
    }

    @Test fun markerSurvivesRestartAndANewBundleRunsAgain() = runBlocking {
        Recorder(listOf(1L)).backfill(marker).runOnce(42)
        val again = Recorder(listOf(1L))
        assertEquals(0, again.backfill(marker).runOnce(42))
        assertEquals(emptyList<Int>(), again.asked)
        assertEquals(1, again.backfill(marker).runOnce(77))
        assertEquals(listOf(77), again.asked)
    }

    @Test fun noPanoramasStillMarksDoneAndNoVersionDoesNothing() = runBlocking {
        val r = Recorder(emptyList())
        assertEquals(0, r.backfill(marker).runOnce(0))
        assertEquals(emptyList<Int>(), r.asked)
        assertEquals(0, r.backfill(marker).runOnce(5))
        assertEquals(listOf(5), r.asked)
        assertEquals(emptyList<List<Long>>(), r.invalidated)
        assertEquals("5", marker.readText())
    }

    @Test fun largeSetsAreInvalidatedInChunks() = runBlocking {
        val r = Recorder((1L..1000L).toList())
        assertEquals(1000, r.backfill(marker).runOnce(1))
        assertEquals(listOf(450, 450, 100), r.invalidated.map { it.size })
    }
}
