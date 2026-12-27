package app.potoq.core.data.contract

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.potoq.core.common.modelfiles.InstalledModelBundle
import app.potoq.core.common.modelfiles.ModelAsset
import app.potoq.core.common.modelfiles.ModelFileProblem
import app.potoq.core.common.modelfiles.ModelFiles
import app.potoq.core.common.time.Clock
import app.potoq.core.data.cleanup.RealCleanupRepository
import app.potoq.core.data.library.SyntheticLibrary
import app.potoq.core.data.platform.RealSettingsRepository
import app.potoq.core.data.search.SearchCore
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.PotoqDatabases
import app.potoq.core.database.index.IndexDao
import app.potoq.core.database.index.SimilarGroupEntity
import app.potoq.core.database.index.SimilarMemberEntity
import app.potoq.core.database.media.rawQuery
import app.potoq.core.database.user.AlbumEntity
import app.potoq.core.database.user.AlbumItemEntity
import app.potoq.core.database.user.AlbumOrigins
import app.potoq.core.database.user.AlbumTypes
import app.potoq.core.database.user.FolderAttrEntity
import app.potoq.core.domain.MediaActions
import app.potoq.core.model.RawPair
import app.potoq.core.media.sync.MediaSyncer
import app.potoq.core.media.store.MediaStoreScanner
import app.potoq.core.media.store.MediaAccess
import app.potoq.core.media.action.MediaWriteRequests
import app.potoq.core.database.write
import app.potoq.core.database.media.MediaSignatures
import app.potoq.core.database.media.SourceCodes
import app.potoq.core.database.media.MediaTypes
import app.potoq.core.database.media.MediaEntity
import app.potoq.core.data.media.RealMediaActions
import app.potoq.core.index.vector.VectorIndex
import app.potoq.core.ml.api.ModelStatus
import app.potoq.core.ml.runtime.ModelRuntime
import app.potoq.core.ml.vector.KotlinVectorKernel
import app.potoq.core.model.ActionResult
import app.potoq.core.model.CleanupKind
import app.potoq.core.model.ComputeBackend
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.settings.SettingsStore
import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 가짜 계약으로는 못 보는 실제 경로(아키텍처 리뷰 c2 M3): 묶음 일괄 휴지통, 지우기 경고 SQL, 검색 기록 끄기.
 * 합성 미러(DB 행만) 위에서 돈다. 개인 사진·실제 MediaStore 를 쓰지 않는다(휴지통은 가짜 MediaActions 가 받는다).
 */
private class PathEnv {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val now = System.currentTimeMillis()
    val dir = File(context.cacheDir, "path-test").apply { deleteRecursively(); mkdirs() }
    val db: PotoqDatabase

    init {
        context.deleteDatabase(NAME)
        db = PotoqDatabases.build(context, kotlinx.coroutines.Dispatchers.IO, NAME)
        runBlocking { SyntheticLibrary.populate(db, 120, now) }
    }

    private val noModel = object : ModelFiles {
        override val installed: StateFlow<InstalledModelBundle?> = MutableStateFlow(null)
        override suspend fun reportUnusable(asset: ModelAsset, problem: ModelFileProblem, detail: String) = Unit
    }
    private val runtime = ModelRuntime(context, noModel)
    private val vectors = VectorIndex(dir, db.indexDao(), KotlinVectorKernel)
    /** 묶음 카드는 모델이 있을 때만 센다: 설치된 것처럼. */
    private val installed = object : ModelStatus {
        override val bundleKey: String = "path-test"
        override val backends: StateFlow<Map<String, ComputeBackend>> = MutableStateFlow(emptyMap())
        override suspend fun warmUp() = Unit
    }
    private val core = SearchCore(db.mediaDao(), db.indexDao(), db.indexQueryDao(), vectors, runtime, installed, Clock.SYSTEM, app.potoq.core.data.library.AlbumScopes(db.albumDao(), Clock.SYSTEM))

    /** 휴지통 요청을 받아 적기만 한다. */
    val trashCalls = ArrayList<List<MediaRef>>()
    private val actions = java.lang.reflect.Proxy.newProxyInstance(
        MediaActions::class.java.classLoader, arrayOf(MediaActions::class.java),
    ) { _, m, args ->
        if (m.name == "trash") {
            @Suppress("UNCHECKED_CAST")
            trashCalls += (args!![0] as Collection<MediaRef>).toList()
            ActionResult.Done
        } else {
            throw UnsupportedOperationException(m.name)
        }
    } as MediaActions
    val cleanup = RealCleanupRepository(db, db.indexDao(), db.indexQueryDao(), db.pickProgressDao(), core, actions, Clock.SYSTEM)

    val settings = RealSettingsRepository(
        SettingsStore(
            androidx.datastore.preferences.core.PreferenceDataStoreFactory.create {
                File(dir, "path-test-settings.preferences_pb").apply { delete() }
            },
        ),
        db.searchHistoryDao(),
    )

    /** 정리 대상이 되는 사진(즐겨찾기 아님, 보호 폴더 없음). [bucket] 을 주면 그 폴더에서만. */
    suspend fun imageIds(n: Int, bucket: Long? = null): List<Long> =
        db.mediaDao().ids(
            rawQuery(
                "SELECT m.id AS id, m.media_type AS media_type FROM media m WHERE m.media_type = 1 AND m.is_favorite = 0 AND m.is_trashed = 0" +
                    (bucket?.let { " AND m.bucket_id = $it" } ?: "") + " ORDER BY m.sort_key DESC LIMIT $n",
                emptyList(),
            ),
        ).map { it.id }

    suspend fun burstGroup(ids: List<Long>, dayKey: Int) {
        db.indexDao().replaceGroups(
            IndexDao.GROUP_BURST, listOf(dayKey),
            listOf(
                SimilarGroupEntity(
                    kind = IndexDao.GROUP_BURST, dayKey = dayKey, startMs = now, endMs = now, bestMediaId = ids.first(),
                    totalBytes = 0, count = ids.size, ver = 1,
                ) to ids.mapIndexed { i, id -> SimilarMemberEntity(0, id, 1f, i) },
            ),
        )
    }

    /** 데이터만 읽는 경고 경로용(MediaStore 를 건드리지 않는다). */
    val actionsReal by lazy {
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
        val syncer = MediaSyncer(db, db.mediaDao(), db.relinkDao(), MediaStoreScanner(context), MediaAccess(context), Clock.SYSTEM, scope)
        RealMediaActions(db, db.mediaDao(), db.mediaFlagDao(), MediaWriteRequests(context), syncer)
    }

    /** 합성 미러 행 하나(파일 없음). */
    suspend fun put(id: Long, name: String, mime: String, bucket: Long, taken: Long?) {
        val path = "DCIM/B$bucket/"
        db.write {
            db.mediaDao().upsert(
                listOf(
                    MediaEntity(
                        id = id, volumeName = "external_primary", mediaType = MediaTypes.IMAGE, mime = mime, displayName = name,
                        relativePath = path, bucketId = bucket, bucketName = "B$bucket", dateTaken = taken, dateAdded = now / 1000,
                        dateModified = now / 1000, generationModified = id, sortKey = taken ?: now, dayKey = 20261226, monthKey = 202612,
                        sizeBytes = 1_000, width = 10, height = 10, orientation = 0, durationMs = null, source = SourceCodes.CAMERA,
                        screenshotApp = null, mediaSig = MediaSignatures.of(path, name, 1_000, taken ?: now),
                    ),
                ),
            )
        }
    }

    suspend fun album(type: Int, name: String, protected: Boolean, vararg ids: Long): Long {
        val dao = db.albumDao()
        val id = dao.insert(AlbumEntity(type = type, name = name, createdAt = now, updatedAt = now, isProtected = protected))
        dao.insertItems(ids.map { AlbumItemEntity(id, it, null, now, if (type == AlbumTypes.USER) AlbumOrigins.USER else AlbumOrigins.AUTO) })
        return id
    }

    fun close() {
        db.close()
        context.deleteDatabase(NAME)
        dir.deleteRecursively()
    }

    private companion object {
        const val NAME = "path-test.db"
    }
}

@RunWith(AndroidJUnit4::class)
class RealPathContractTest {
    private lateinit var env: PathEnv
    @Before fun setUp() { env = PathEnv() }
    @After fun tearDown() { if (::env.isInitialized) env.close() }

    private fun ref(id: Long) = MediaRef(id, MediaKind.IMAGE)

    @Test fun trashReviewTrashesOnlyGroupMembersInOneCall() = runBlocking {
        val ids = env.imageIds(8)
        env.burstGroup(ids.take(3), dayKey = 1)
        env.burstGroup(ids.drop(3).take(3), dayKey = 2)
        val outsider = ref(ids.last())

        val discard = listOf(ref(ids[1]), ref(ids[2]), ref(ids[4]), outsider, ref(ids[1]))
        val applied = env.cleanup.trashReview(CleanupKind.SIMILAR_BURST, discard)

        assertThat(applied.result).isEqualTo(ActionResult.Done)
        assertThat(applied.trashed).containsExactly(ref(ids[1]), ref(ids[2]), ref(ids[4])).inOrder()
        assertThat(env.trashCalls).containsExactly(applied.trashed)
        assertThat(env.cleanup.applyReview(CleanupKind.SIMILAR_BURST, listOf(outsider))).isEqualTo(ActionResult.Done)
        assertThat(env.trashCalls).hasSize(1)
    }

    @Test fun cardCountEqualsReviewDefaultEqualsTrashedAndTotalCountsEachPhotoOnce() = runBlocking {
        val ids = env.imageIds(9, bucket = 1L)
        env.burstGroup(ids.take(4), dayKey = 1)
        env.burstGroup(ids.drop(4).take(3), dayKey = 2)
        env.album(AlbumTypes.USER, "여행", protected = false, ids[2]) // 내 앨범 사진은 미리 남김

        val summary = env.cleanup.summary().first()
        val review = env.cleanup.review(CleanupKind.SIMILAR_BURST).first()
        val card = summary.cards.single { it.kind == CleanupKind.SIMILAR_BURST }
        val expected = listOf(ids[1], ids[3], ids[5], ids[6]).map(::ref)
        assertThat(review.defaultDiscard.map { it.item.ref }).containsExactlyElementsIn(expected)
        assertThat(card.count).isEqualTo(review.defaultDiscard.size)
        assertThat(card.bytes).isEqualTo(review.defaultDiscardBytes)

        val union = LinkedHashSet<Long>()
        listOf(CleanupKind.SIMILAR_BURST, CleanupKind.DUPLICATE).forEach { k -> union += env.cleanup.review(k).first().defaultDiscard.map { it.item.ref.id } }
        listOf(CleanupKind.BLURRY, CleanupKind.OLD_CAPTURE).forEach { k -> union += env.cleanup.candidateRefs(k).map { it.id } }
        val unionBytes = if (union.isEmpty()) 0L else env.db.indexQueryDao().sizes(
            rawQuery("SELECT m.id AS media_id, COALESCE(m.size_bytes, 0) AS size_bytes, m.media_type FROM media m WHERE m.id IN (${union.joinToString(",")})", emptyList()),
        ).sumOf { it.sizeBytes }
        assertThat(summary.reclaimableBytes).isEqualTo(unionBytes)

        val applied = env.cleanup.trashReview(CleanupKind.SIMILAR_BURST, review.defaultDiscard.map { it.item.ref })
        assertThat(applied.trashed.size).isEqualTo(card.count)
    }

    @Test fun warningsListUserAndProtectedAlbumsAndProtectedFolders() = runBlocking {
        val (inUser, inProtectedSmart, inPlainSmart) = env.imageIds(3, bucket = 1L)
        val shot = env.imageIds(1, bucket = 2L).single()
        val user = env.album(AlbumTypes.USER, "여행", protected = false, inUser)
        val guarded = env.album(AlbumTypes.SMART, "가족", protected = true, inProtectedSmart)
        env.album(AlbumTypes.SMART, "음식", protected = false, inPlainSmart)
        env.db.albumDao().putFolderAttr(FolderAttrEntity(bucketId = 2L, isProtected = true))

        val ids = listOf(inUser, inProtectedSmart, inPlainSmart, shot)
        val albums = env.db.mediaDao().warnedAlbums(ids)
        assertThat(albums.map { it.mediaId to it.albumId }).containsExactly(inUser to user, inProtectedSmart to guarded)
        assertThat(albums.single { it.albumId == guarded }.isProtected).isTrue()
        assertThat(albums.single { it.albumId == user }.isProtected).isFalse()

        val folders = env.db.mediaDao().protectedFolders(ids)
        assertThat(folders.map { it.mediaId to it.albumId }).containsExactly(shot to 2L)
        assertThat(folders.single().name).isEqualTo("Screenshots")
        assertThat(folders.single().isProtected).isTrue()
    }

    @Test fun rawPairsAreFoundOnlyForTrueRawJpegPairs() = runBlocking {
        val t = env.now - 86_400_000L
        env.put(10_001, "DSC_0001.ARW", "image/x-sony-arw", 9, t)
        env.put(10_002, "dsc_0001.JPG", "image/jpeg", 9, t + 300)          // 짝
        env.put(10_003, "DSC_0002.dng", "image/x-adobe-dng", 9, t + 10_000)
        env.put(10_004, "DSC_0002.jpg", "image/jpeg", 9, t + 15_000)        // 5초 차이: 짝 아님
        env.put(10_005, "DSC_0003.dng", "image/x-adobe-dng", 9, t + 20_000)
        env.put(10_006, "DSC_0003.jpg", "image/jpeg", 8, t + 20_000)        // 다른 폴더
        env.put(10_007, "DSC_0004.jpg", "image/jpeg", 9, t + 30_000)
        env.put(10_008, "DSC_0004.heic", "image/heic", 9, t + 30_000)       // RAW 없음
        env.put(10_009, "DSC_0005.dng", "image/x-adobe-dng", 9, t + 40_000)
        env.put(10_010, "DSC_0005.jpg", "image/jpeg", 9, t + 40_000)
        env.put(10_011, "DSC_0005.heic", "image/heic", 9, t + 40_000)       // DNG 쪽은 후보 둘: 짝 없음
        env.put(10_012, "DSC_0006.dng", "image/x-adobe-dng", 9, null)
        env.put(10_013, "DSC_0006.jpg", "image/jpeg", 9, null)              // 시각 모름
        env.put(10_014, "DSC_0007.dng", "image/x-adobe-dng", 9, t + 50_000)
        env.put(10_015, "DSC_0007.jpg", "image/jpeg", 9, t + 50_000)        // 둘 다 지움: 남는 짝 없음

        val all = (10_001L..10_015L).filter { it != 10_002L && it != 10_010L && it != 10_015L }.map(::ref) + ref(10_015)
        val w = env.actionsReal.deletionWarnings(all)
        assertThat(w.rawPairs).containsExactly(RawPair(ref(10_001), ref(10_002), pairIsRaw = false))
        assertThat(w.hasWarnings).isFalse()

        val fromJpeg = env.actionsReal.deletionWarnings(listOf(ref(10_010)))
        assertThat(fromJpeg.rawPairs).containsExactly(RawPair(ref(10_010), ref(10_009), pairIsRaw = true))
    }

    @Test fun turningHistoryOffClearsItOnce() = runBlocking {
        val history = env.db.searchHistoryDao()
        history.record("바다", "{\"t\":\"바다\"}", env.now)
        history.record("고양이", "{\"t\":\"고양이\"}", env.now + 1)

        env.settings.update { it.copy(stripLocationByDefault = !it.stripLocationByDefault) }
        assertThat(history.recent().first()).hasSize(2)

        env.settings.update { it.copy(saveSearchHistory = false) }
        assertThat(env.settings.settings().first().saveSearchHistory).isFalse()
        assertThat(history.recent().first()).isEmpty()

        env.settings.update { it.copy(saveSearchHistory = true) }
        history.record("산", "{\"t\":\"산\"}", env.now + 2)
        env.settings.update { it.copy(saveSearchHistory = true) }
        assertThat(history.recent().first()).hasSize(1)
    }

    @Test fun setSaveSearchHistoryReturnsWipedCountAndNothingComesBack() = runBlocking {
        val history = env.db.searchHistoryDao()
        repeat(3) { history.record("q$it", "{\"t\":\"q$it\"}", env.now + it) }
        assertThat(env.settings.setSaveSearchHistory(false)).isEqualTo(3)
        assertThat(env.settings.setSaveSearchHistory(false)).isEqualTo(0)
        assertThat(env.settings.setSaveSearchHistory(true)).isEqualTo(0)
        assertThat(history.recent().first()).isEmpty()
    }
}
