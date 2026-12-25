package app.potoq.core.data.contract

import app.potoq.core.media.exif.ExifReader
import android.content.ContentUris
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.potoq.core.common.time.Clock
import app.potoq.core.data.library.AlbumScopes
import app.potoq.core.data.library.RealLibraryRepository
import app.potoq.core.data.media.RealMediaActions
import app.potoq.core.data.media.RealTrashRepository
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.PotoqDatabases
import app.potoq.core.media.action.MediaWriteRequests
import app.potoq.core.media.store.MediaAccess
import app.potoq.core.media.store.MediaStoreScanner
import app.potoq.core.media.sync.MediaSyncer
import app.potoq.core.model.ActionResult
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import app.potoq.core.testing.contract.MediaActionsContract
import app.potoq.core.testing.contract.confirmedBy
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 실제 [RealMediaActions] 가 계약을 지키는지. 기기의 실제 사진은 건드리지 않는다: 이 시험이 `Pictures/PotoqTest/` 에
 * 넣은 단색 JPEG 만 쓰고 끝에 지운다.
 *
 * 시스템 확인 대화상자는 띄우지 않는다. 시험 앱이 만든 파일이므로 소유자로서 MediaStore 를 같은 상태로 바꾼 뒤
 * `complete(granted = true)` 를 부른다(= 사용자가 승인한 뒤와 같은 상태). 확인하는 것: 낙관적 반영, 동기화 후 일치,
 * 토큰 1회성, 경고 집계, 휴지통 목록·요약.
 */
@RunWith(AndroidJUnit4::class)
class RealMediaActionsContractTest : MediaActionsContract() {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val created = ArrayList<Uri>()
    private lateinit var db: PotoqDatabase
    private lateinit var syncer: MediaSyncer
    private lateinit var library: RealLibraryRepository
    private lateinit var actions: RealMediaActions
    private lateinit var trash: RealTrashRepository

    @Before fun setUp() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        listOf(android.Manifest.permission.READ_MEDIA_IMAGES, android.Manifest.permission.READ_MEDIA_VIDEO)
            .forEach { automation.grantRuntimePermission(context.packageName, it) }
        context.deleteDatabase(NAME)
        db = PotoqDatabases.build(context, Dispatchers.IO, NAME)
        val access = MediaAccess(context)
        syncer = MediaSyncer(db, db.mediaDao(), db.relinkDao(), MediaStoreScanner(context), access, Clock.SYSTEM, scope)
        library = RealLibraryRepository(db, db.mediaDao(), AlbumScopes(db.albumDao(), Clock.SYSTEM), syncer, access, ExifReader(context))
        actions = RealMediaActions(db, db.mediaDao(), db.mediaFlagDao(), MediaWriteRequests(context), syncer)
        trash = RealTrashRepository(db, db.mediaDao(), Clock.SYSTEM)
        insert(6)
        // 첫 동기화는 첫 페이지까지만 기다린다. 두 번째 호출은 첫 동기화가 끝난 뒤 돌므로 끝까지 반영된다.
        runBlocking {
            syncer.sync(whileVisible = false)
            syncer.sync(whileVisible = false)
        }
    }

    @After fun tearDown() {
        created.forEach { runCatching { context.contentResolver.delete(it, null, null) } }
        // 앱 범위에서 도는 동기화가 끝난 뒤 DB 를 닫는다(닫힌 연결에서 문장을 돌리면 네이티브 SQLite 가 죽는다).
        runBlocking { scope.coroutineContext[kotlinx.coroutines.Job]!!.cancelAndJoin() }
        db.close()
        context.deleteDatabase(NAME)
    }

    override fun actions() = actions
    override fun library() = library

    /** 이 시험이 넣은 사진만, 최신순. */
    override suspend fun knownRefs(count: Int): List<MediaRef> =
        created.map { MediaRef(ContentUris.parseId(it), MediaKind.IMAGE) }.take(count)

    override suspend fun approve(result: ActionResult, op: Op, refs: List<MediaRef>): ActionResult {
        if (result !is ActionResult.NeedsUserConfirmation) return result
        val values = ContentValues().apply {
            when (op) {
                Op.TRASH -> put(MediaStore.MediaColumns.IS_TRASHED, 1)
                Op.RESTORE -> put(MediaStore.MediaColumns.IS_TRASHED, 0)
                Op.FAVORITE -> put(MediaStore.MediaColumns.IS_FAVORITE, 1)
                Op.UNFAVORITE -> put(MediaStore.MediaColumns.IS_FAVORITE, 0)
            }
        }
        for (ref in refs) {
            val uri = ContentUris.withAppendedId(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ref.id)
            val extras = android.os.Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }
            context.contentResolver.update(uri, values, extras)
        }
        return result.confirmedBy(actions)
    }

    @Test fun trashedPhotoKeepsIdAndShowsInTrash() = runTest {
        val refs = knownRefs(1)
        approve(actions.trash(refs), Op.TRASH, refs)
        assertThat(trash.summary().first().count).isAtLeast(1)
        // 휴지통 사진은 미러에 is_trashed 로 남는다(같은 id, 되살리면 분석 결과 유지).
        assertThat(db.mediaDao().byId(refs.single().id)?.isTrashed).isTrue()
        approve(actions.restore(refs), Op.RESTORE, refs)
        assertThat(db.mediaDao().byId(refs.single().id)?.isTrashed).isFalse()
    }

    @Test fun cancelledRequestChangesNothing() = runTest {
        val refs = knownRefs(1)
        val result = actions.trash(refs)
        if (result is ActionResult.NeedsUserConfirmation) actions.complete(result.token, granted = false)
        assertThat(library.item(refs.single()).first()).isNotNull()
    }

    private fun insert(count: Int) {
        val jpeg = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(90, 140, 190)) }
            .let { b -> java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 80, it); b.recycle() }.toByteArray() }
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val now = System.currentTimeMillis()
        repeat(count) { i ->
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "potoq_actions_${System.nanoTime()}_$i.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/PotoqTest/")
                put(MediaStore.Images.Media.DATE_TAKEN, now - i * 60_000L)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(collection, values) ?: error("insert failed")
            context.contentResolver.openOutputStream(uri)!!.use { it.write(jpeg) }
            context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            created += uri
        }
    }

    private companion object {
        const val NAME = "actions-contract-test.db"
    }
}
