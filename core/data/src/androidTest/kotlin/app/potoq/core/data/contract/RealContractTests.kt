package app.potoq.core.data.contract

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.potoq.core.common.time.Clock
import app.potoq.core.data.album.RealAlbumRepository
import app.potoq.core.data.basket.RealBasketRepository
import app.potoq.core.data.library.AlbumScopes
import app.potoq.core.data.library.RealLibraryRepository
import app.potoq.core.data.library.SyntheticLibrary
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.PotoqDatabases
import app.potoq.core.database.media.rawQuery
import app.potoq.core.domain.AlbumRepository
import app.potoq.core.media.share.PdfBuilder
import app.potoq.core.media.share.ShareFiles
import app.potoq.core.media.store.MediaAccess
import app.potoq.core.media.store.MediaStoreScanner
import app.potoq.core.media.sync.MediaSyncer
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.testing.contract.AlbumRepositoryContract
import app.potoq.core.testing.contract.BasketRepositoryContract
import app.potoq.core.testing.contract.LibraryRepositoryContract
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith

/**
 * 실제 구현이 `:core:testing` 계약을 통과하는지(ARCHITECTURE 5.1). 합성 미러(DB 행만, MediaStore 파일 없음) 위에서 돈다.
 * MediaActions 계약은 시스템 확인 대화상자·MediaStore 쓰기가 필요해 여기서 돌리지 않는다(기기 수동 확인, STATUS 참고).
 */
private class Env {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val db: PotoqDatabase

    init {
        context.deleteDatabase(NAME)
        db = PotoqDatabases.build(context, Dispatchers.IO, NAME)
        runBlocking { SyntheticLibrary.populate(db, 500, System.currentTimeMillis()) }
    }

    private val access = MediaAccess(context)
    val scopes = AlbumScopes(db.albumDao(), Clock.SYSTEM)
    val library = RealLibraryRepository(
        db, db.mediaDao(), scopes,
        MediaSyncer(db, db.mediaDao(), db.relinkDao(), MediaStoreScanner(context), access, Clock.SYSTEM, scope),
        access,
    )
    val albums = RealAlbumRepository(db, db.mediaDao(), db.albumDao(), scopes, Clock.SYSTEM, db.placeDao())
    val basket = RealBasketRepository(
        db, db.basketDao(), db.mediaDao(), db.sentRecordDao(), dagger.Lazy<AlbumRepository> { albums },
        ShareFiles(context), PdfBuilder(context), Clock.SYSTEM, scope,
    )

    suspend fun knownRefs(count: Int): List<MediaRef> =
        db.mediaDao().ids(rawQuery("SELECT m.id AS id, m.media_type AS media_type FROM media m WHERE m.is_trashed = 0 AND m.volume_present = 1 ORDER BY m.sort_key DESC LIMIT $count", emptyList()))
            .map { MediaRef(it.id, if (it.mediaType == 3) MediaKind.VIDEO else MediaKind.IMAGE) }

    fun close() {
        db.close()
        context.deleteDatabase(NAME)
    }

    private companion object {
        const val NAME = "contract-test.db"
    }
}

@RunWith(AndroidJUnit4::class)
class RealLibraryContractTest : LibraryRepositoryContract() {
    private lateinit var env: Env
    @Before fun setUp() { env = Env() }
    @After fun tearDown() = env.close()
    override fun subject() = env.library
    override suspend fun knownRefs(count: Int) = env.knownRefs(count)
}

@RunWith(AndroidJUnit4::class)
class RealAlbumContractTest : AlbumRepositoryContract() {
    private lateinit var env: Env
    @Before fun setUp() { env = Env() }
    @After fun tearDown() = env.close()
    override fun subject() = env.albums
    override suspend fun knownRefs(count: Int) = env.knownRefs(count)
}

@RunWith(AndroidJUnit4::class)
class RealBasketContractTest : BasketRepositoryContract() {
    private lateinit var env: Env
    @Before fun setUp() { env = Env() }
    @After fun tearDown() = env.close()
    override fun subject() = env.basket
    override suspend fun knownRefs(count: Int) = env.knownRefs(count)
}
