package app.potoq.core.analysis

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.potoq.core.analysis.stage.PlaceClusterStage
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.PotoqDatabases
import app.potoq.core.database.index.PlaceStates
import app.potoq.core.database.media.MediaEntity
import app.potoq.core.database.media.MediaTypes
import app.potoq.core.database.media.SourceCodes
import app.potoq.core.media.boundary.DecodeFailure
import app.potoq.core.media.boundary.DecodeRequest
import app.potoq.core.media.boundary.DecodeResult
import app.potoq.core.media.boundary.DecodedImage
import app.potoq.core.media.boundary.GeoPoint
import app.potoq.core.media.boundary.MediaDecoder
import app.potoq.core.media.boundary.VideoFrame
import app.potoq.core.model.MediaRef
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** 장소 단계: 위치 읽기·되살리기·묶기·결정 유지. 가짜 행과 가짜 위치만 쓴다(실제 사진 없음). */
@RunWith(AndroidJUnit4::class)
class PlaceClusterStageTest {
    private lateinit var db: PotoqDatabase
    private val now = 1_800_000_000_000L
    private val reads = ArrayList<Long>()

    // 1..60: 시청 근처, 61..80: 2km 북쪽, 81..85: 위치 없음, 86: 읽기 실패(파일 없음), 87: 휴지통
    private fun geoOf(id: Long): GeoPoint? = when (id) {
        in 1L..60L -> GeoPoint(375_665_000 + (id % 7).toInt() * 300, 1_269_780_000 + (id % 5).toInt() * 300)
        in 61L..80L -> GeoPoint(375_845_000 + (id % 3).toInt() * 300, 1_269_780_000)
        else -> null
    }

    private val decoder = object : MediaDecoder {
        override suspend fun decode(ref: MediaRef, request: DecodeRequest): DecodeResult<DecodedImage> = error("unused")
        override suspend fun decodeVideoFrames(ref: MediaRef, request: DecodeRequest, positions: List<Float>): DecodeResult<List<VideoFrame>> = error("unused")
        override suspend fun decodeExternal(uri: String, request: DecodeRequest): DecodeResult<DecodedImage> = error("unused")
        override suspend fun readLocation(ref: MediaRef): DecodeResult<GeoPoint?> {
            reads += ref.id
            return if (ref.id == 86L) DecodeResult.Failed(DecodeFailure.NOT_FOUND, retryable = false) else DecodeResult.Ok(geoOf(ref.id))
        }
    }

    @Before fun setUp() = runBlocking<Unit> {
        db = PotoqDatabases.build(InstrumentationRegistry.getInstrumentation().targetContext, Dispatchers.IO, name = null)
        db.mediaDao().upsert((1L..87L).map { media(it, now - it * 60_000, trashed = it == 87L) })
    }

    @After fun tearDown() = db.close()

    @Test fun readsClustersAndKeepsDecisions() = runBlocking<Unit> {
        val stage = PlaceClusterStage(db.placeDao(), decoder) { true }
        stage.afterBatch(emptySet())
        assertThat(reads.toSet()).isEqualTo((1L..86L).toSet()) // 휴지통 제외
        var clusters = db.placeDao().clusters().sortedByDescending { it.count }
        assertThat(clusters.map { it.count }).containsExactly(60, 20).inOrder()
        assertThat(clusters.all { it.state == PlaceStates.NEW && it.radiusM == 150 }).isTrue()

        // 다시 돌려도 읽지 않고 id 가 그대로
        reads.clear()
        db.placeDao().setState(clusters[0].id, PlaceStates.DISMISSED)
        db.placeDao().accept(clusters[1].id, albumId = 77)
        stage.afterBatch(emptySet())
        assertThat(reads).isEmpty()
        val again = db.placeDao().clusters().associateBy { it.id }
        assertThat(again.keys).isEqualTo(clusters.map { it.id }.toSet())
        assertThat(again.getValue(clusters[0].id).state).isEqualTo(PlaceStates.DISMISSED)
        assertThat(again.getValue(clusters[1].id).albumId).isEqualTo(77L)

        // 미러 동기화가 위치를 지운 것처럼: 되살린다
        (1L..60L).forEach { db.placeDao().setMediaGeo(it, null, null) }
        stage.afterBatch(emptySet())
        assertThat(reads).isEmpty()
        clusters = db.placeDao().clusters().sortedByDescending { it.count }
        assertThat(clusters.first().count).isEqualTo(60)
    }

    @Test fun noPermissionReadsNothing() = runBlocking<Unit> {
        PlaceClusterStage(db.placeDao(), decoder) { false }.afterBatch(emptySet())
        assertThat(reads).isEmpty()
        assertThat(db.placeDao().clusters()).isEmpty()
    }

    private fun media(id: Long, sortKey: Long, trashed: Boolean = false) = MediaEntity(
        id = id,
        volumeName = "external_primary",
        mediaType = MediaTypes.IMAGE,
        mime = "image/jpeg",
        displayName = "fake_$id.jpg",
        relativePath = "DCIM/Camera/",
        bucketId = 1,
        bucketName = "Camera",
        dateTaken = sortKey,
        dateAdded = sortKey / 1000,
        dateModified = sortKey / 1000,
        generationModified = id,
        sortKey = sortKey,
        dayKey = 20260101,
        monthKey = 202601,
        sizeBytes = 1000 + id,
        width = 4000,
        height = 3000,
        orientation = 0,
        durationMs = null,
        isFavorite = false,
        isTrashed = trashed,
        source = SourceCodes.CAMERA,
        screenshotApp = null,
        mediaSig = "sig$id",
    )
}
