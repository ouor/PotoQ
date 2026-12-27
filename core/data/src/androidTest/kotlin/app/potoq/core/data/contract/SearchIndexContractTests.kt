package app.potoq.core.data.contract

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.potoq.core.common.modelfiles.InstalledModelBundle
import app.potoq.core.common.modelfiles.ModelAsset
import app.potoq.core.common.modelfiles.ModelFileProblem
import app.potoq.core.common.modelfiles.ModelFiles
import app.potoq.core.common.time.Clock
import app.potoq.core.data.album.AutoAlbumWriter
import app.potoq.core.data.cleanup.RealCleanupRepository
import app.potoq.core.data.library.SyntheticLibrary
import app.potoq.core.data.search.RealSearchRepository
import app.potoq.core.data.search.SearchCore
import app.potoq.core.data.similar.RealSimilarRepository
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.PotoqDatabases
import app.potoq.core.database.index.OcrTextEntity
import app.potoq.core.database.media.rawQuery
import app.potoq.core.domain.MediaActions
import app.potoq.core.index.text.TextNormalizer
import app.potoq.core.index.vector.VectorIndex
import app.potoq.core.media.boundary.DecodeRequest
import app.potoq.core.media.boundary.DecodeResult
import app.potoq.core.media.boundary.DecodedImage
import app.potoq.core.media.boundary.GeoPoint
import app.potoq.core.media.boundary.MediaDecoder
import app.potoq.core.media.boundary.VideoFrame
import app.potoq.core.ml.runtime.ModelRuntime
import app.potoq.core.ml.util.Vectors
import app.potoq.core.ml.vector.KotlinVectorKernel
import app.potoq.core.model.ActionResult
import app.potoq.core.model.CleanupKind
import app.potoq.core.model.ComputeBackend
import app.potoq.core.model.MatchKind
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.model.PeriodPreset
import app.potoq.core.model.PickProgress
import app.potoq.core.model.SearchPhase
import app.potoq.core.model.SearchQuery
import app.potoq.core.settings.SettingsStore
import app.potoq.core.testing.contract.SearchRepositoryContract
import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 코어 A 실제 구현(검색·비슷한 사진·정리) 기기 테스트. 합성 미러(DB 행만) + 합성 벡터·OCR 행, 모델 없음(의미 검색 꺼짐).
 * 개인 사진·실제 MediaStore 를 쓰지 않는다.
 */
private class IndexEnv {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val now = System.currentTimeMillis()
    val db: PotoqDatabase
    val dir = File(context.cacheDir, "index-test").apply { deleteRecursively() }

    init {
        context.deleteDatabase(NAME)
        db = PotoqDatabases.build(context, kotlinx.coroutines.Dispatchers.IO, NAME)
        runBlocking { SyntheticLibrary.populate(db, 400, now) }
    }

    private val noModel = object : ModelFiles {
        override val installed: StateFlow<InstalledModelBundle?> = MutableStateFlow(null)
        override suspend fun reportUnusable(asset: ModelAsset, problem: ModelFileProblem, detail: String) = Unit
    }
    val runtime = ModelRuntime(context, noModel)
    val vectors = VectorIndex(dir, db.indexDao(), KotlinVectorKernel)
    val core = SearchCore(db.mediaDao(), db.indexDao(), db.indexQueryDao(), vectors, runtime, runtime, Clock.SYSTEM, app.potoq.core.data.library.AlbumScopes(db.albumDao(), Clock.SYSTEM))
    val search = RealSearchRepository(
        db, core, db.indexQueryDao(), db.searchHistoryDao(), db.albumDao(),
        AutoAlbumWriter(db, db.albumDao(), db.mediaDao(), Clock.SYSTEM), Clock.SYSTEM,
        SettingsStore(
            androidx.datastore.preferences.core.PreferenceDataStoreFactory.create {
                File(dir.parentFile, "index-test-settings.preferences_pb").apply { delete() }
            },
        ),
    )
    val trashed = ArrayList<MediaRef>()
    private val actions = java.lang.reflect.Proxy.newProxyInstance(
        MediaActions::class.java.classLoader, arrayOf(MediaActions::class.java),
    ) { _, m, args ->
        if (m.name == "trash") {
            @Suppress("UNCHECKED_CAST")
            trashed += args!![0] as Collection<MediaRef>
            ActionResult.Done
        } else {
            throw UnsupportedOperationException(m.name)
        }
    } as MediaActions
    val cleanup = RealCleanupRepository(db, db.indexDao(), db.indexQueryDao(), db.pickProgressDao(), core, actions, Clock.SYSTEM)
    private val noDecoder = object : MediaDecoder {
        override suspend fun decode(ref: MediaRef, request: DecodeRequest): DecodeResult<DecodedImage> = error("unused")
        override suspend fun decodeVideoFrames(ref: MediaRef, request: DecodeRequest, positions: List<Float>): DecodeResult<List<VideoFrame>> = error("unused")
        override suspend fun decodeExternal(uri: String, request: DecodeRequest): DecodeResult<DecodedImage> = error("unused")
        override suspend fun readLocation(ref: MediaRef): DecodeResult<GeoPoint?> = error("unused")
    }
    val similar = RealSimilarRepository(db.indexQueryDao(), vectors, core, runtime, noDecoder)

    suspend fun imageIds(n: Int): List<Long> =
        db.mediaDao().ids(rawQuery("SELECT m.id AS id, m.media_type AS media_type FROM media m WHERE m.media_type = 1 AND m.is_favorite = 0 ORDER BY m.sort_key DESC LIMIT $n", emptyList()))
            .map { it.id }

    fun close() {
        db.close()
        context.deleteDatabase(NAME)
        dir.deleteRecursively()
    }

    companion object {
        const val NAME = "index-contract-test.db"
    }
}

@RunWith(AndroidJUnit4::class)
class RealSearchContractTest : SearchRepositoryContract() {
    private lateinit var env: IndexEnv
    @Before fun setUp() { env = IndexEnv() }
    @After fun tearDown() { if (::env.isInitialized) env.close() }
    override fun subject() = env.search
}

@RunWith(AndroidJUnit4::class)
class SearchIndexBehaviourTest {
    private lateinit var env: IndexEnv
    @Before fun setUp() { env = IndexEnv() }
    @After fun tearDown() { if (::env.isInitialized) env.close() }

    private fun unit(seed: Int) = Random(seed).let { r -> Vectors.l2Normalize(FloatArray(768) { r.nextFloat() - 0.5f }) }

    @Test fun ocrTextIsFoundAndTrashIsFiltered() = runBlocking {
        val id = env.imageIds(1).single()
        val raw = "포톡상회 거래명세서\n서울우유 1L 2,500원\n합계 48,000원"
        val norm = TextNormalizer.normalize(raw)
        env.db.indexDao().putOcr(OcrTextEntity(id, raw, norm, "[]", 1), TextNormalizer.gramsColumn(norm))

        val r = env.search.search(SearchQuery("우유")).first { it.phase == SearchPhase.COMPLETE }
        assertThat(r.semanticAvailable).isFalse()
        val hit = r.groups.flatMap { it.hits }.single { it.item.ref.id == id }
        assertThat(hit.matched).contains(MatchKind.OCR_TEXT)
        assertThat(hit.score).isWithin(1e-4f).of(0.9f)
        assertThat(hit.snippet!!.text).contains("우유")

        env.db.mediaDao().setTrashed(listOf(id), true)
        val after = env.search.search(SearchQuery("우유")).first { it.phase == SearchPhase.COMPLETE }
        assertThat(after.groups.flatMap { it.hits }.none { it.item.ref.id == id }).isTrue()
    }

    @Test fun relativePeriodLimitsConditionSearch() = runBlocking {
        val r = env.search.search(SearchQuery(relativePeriod = PeriodPreset.THIS_MONTH)).first()
        val range = env.core.parser.rangeOf(PeriodPreset.THIS_MONTH)!!
        val hits = r.groups.flatMap { it.hits }
        assertThat(hits).isNotEmpty()
        assertThat(hits.all { it.item.takenAt in range }).isTrue()
    }

    @Test fun similarRanksNearDuplicateFirstAndSkipsTrash() = runBlocking {
        val ids = env.imageIds(30)
        val base = unit(1)
        ids.forEachIndexed { i, id ->
            val v = if (i == 1) Vectors.l2Normalize(FloatArray(768) { base[it] + 0.01f * (unit(99)[it]) }) else if (i == 2) base.copyOf() else unit(100 + i)
            env.vectors.put(id, listOf(if (i == 0) base else v), ComputeBackend.NPU)
        }
        env.db.mediaDao().setTrashed(listOf(ids[2]), true) // 똑같은 벡터지만 휴지통
        val r = env.similar.similarTo(listOf(MediaRef(ids[0], MediaKind.IMAGE)))
        assertThat(r.available).isTrue()
        val all = r.originals.map { it.item.ref.id } + r.sameDay.map { it.item.ref.id } + r.otherDays.flatMap { d -> d.hits.map { it.item.ref.id } }
        assertThat(all.first()).isEqualTo(ids[1])
        assertThat(all).doesNotContain(ids[2])
        assertThat(all).doesNotContain(ids[0])
        assertThat(env.similar.previewRow(MediaRef(ids[0], MediaKind.IMAGE), 3).first().ref.id).isEqualTo(ids[1])
    }

    @Test fun dayPickGroupKeepsIdAndApplies() = runBlocking {
        val day = env.db.indexDao().groupingRows(env.imageIds(400)).groupBy { it.dayKey }.maxBy { it.value.size }.key
        val id = env.cleanup.dayPickGroup(day)!!
        assertThat(env.cleanup.dayPickGroup(day)).isEqualTo(id)
        val g = env.cleanup.group(id).first()!!
        assertThat(g.members.size).isAtLeast(2)
        assertThat(g.kind).isEqualTo(CleanupKind.DAY_PICK)
        assertThat(env.cleanup.groupIds(CleanupKind.SIMILAR_BURST).first()).doesNotContain(id)

        val keep = setOf(g.members.first().item.ref)
        env.cleanup.savePick(id, PickProgress(1, keep, emptySet()))
        assertThat(env.cleanup.pickProgress(id)).isEqualTo(PickProgress(1, keep, emptySet()))
        assertThat(env.cleanup.apply(id, keep)).isEqualTo(ActionResult.Done)
        assertThat(env.trashed.toSet()).isEqualTo(g.members.map { it.item.ref }.toSet() - keep)
        assertThat(env.cleanup.pickProgress(id)).isNull()
    }

    @Test fun summaryAndCandidatesAgree() = runBlocking {
        val s = env.cleanup.summary().first()
        val large = s.cards.single { it.kind == CleanupKind.LARGE_VIDEO }
        assertThat(large.count).isEqualTo(env.cleanup.candidateRefs(CleanupKind.LARGE_VIDEO).size)
        assertThat(s.cards.single { it.kind == CleanupKind.SIMILAR_BURST }.ready).isFalse() // 모델 없음
        assertThat(s.cards.none { it.kind == CleanupKind.DAY_PICK }).isTrue()
    }
}
