package app.potoq.core.media.sync

import android.Manifest
import android.content.ContentUris
import android.database.ContentObserver
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.common.time.Clock
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.PotoqDatabases
import app.potoq.core.database.write
import app.potoq.core.media.boundary.MediaChange
import app.potoq.core.media.store.MediaAccess
import app.potoq.core.media.store.MediaStoreScanner
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.system.measureNanoTime

/**
 * 실제 MediaStore 동기화 측정(S23U). 기기 사진은 **개수·시간만** 기록한다(TEAM_RULES 개인정보).
 * 시험 파일은 `Pictures/PotoqTest/` 에 넣고 끝에 지운다. 결과: logcat `PotoqSync`.
 */
@RunWith(AndroidJUnit4::class)
class MediaSyncDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var db: PotoqDatabase
    private lateinit var syncer: MediaSyncer
    private lateinit var fixture: MediaStoreFixture
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Before
    fun setUp() {
        PotoqLog.sink = PotoqLog.Sink { _, tag, message, error -> Log.i(tag, message, error) }
        listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION)
            .forEach { instrumentation.uiAutomation.grantRuntimePermission(context.packageName, it) }
        log("access=${MediaAccess(context).level()} pkg=${context.packageName}")
        context.deleteDatabase("sync-test.db")
        db = PotoqDatabases.build(context, Dispatchers.IO, "sync-test.db")
        syncer = MediaSyncer(db, db.mediaDao(), db.relinkDao(), MediaStoreScanner(context), MediaAccess(context), Clock.SYSTEM, scope)
        fixture = MediaStoreFixture(context)
        fixture.cleanup()
    }

    @After
    fun tearDown() {
        fixture.cleanup()
        db.close()
        log("access=${MediaAccess(context).level()} pkg=${context.packageName}")
        context.deleteDatabase("sync-test.db")
    }

    private fun log(msg: String) = Log.i("PotoqSync", msg)

    /** 기다려서 끝까지(첫 동기화는 sync() 가 첫 페이지 뒤 돌아오므로 phase/통계로 끝을 본다). */
    private suspend fun syncToEnd() {
        syncer.sync(whileVisible = true)
        // 같은 Mutex 뒤에 한 번 더 걸면 앞의 것이 끝났음을 보장한다.
        syncer.sync(whileVisible = true)
    }

    @Test
    fun fullThenIncrementalOnRealLibrary(): Unit = runBlocking {
        var firstPageMs = 0.0
        val total = measureNanoTime {
            firstPageMs = measureNanoTime { syncer.sync(whileVisible = true) } / 1e6
            syncer.sync(whileVisible = true)
        } / 1e6
        val count = db.mediaDao().count()
        log("full sync: rows=$count firstPageReturn=%.0f ms total(full+1 incremental)=%.0f ms".format(firstPageMs, total))
        log("full sync stats: ${syncer.lastStats.value}")

        val noop = measureNanoTime { syncer.sync(whileVisible = true) } / 1e6
        log("incremental (no change): %.0f ms stats=${syncer.lastStats.value}".format(noop))
        assertThat(count).isGreaterThan(0)
    }

    @Test
    fun newPhotoReachesMirrorQuickly(): Unit = runBlocking {
        syncToEnd()
        // ContentObserver 알림 지연 측정
        val thread = HandlerThread("obs").apply { start() }
        val latch = CountDownLatch(1)
        var notifiedAt = 0L
        val observer = object : ContentObserver(Handler(thread.looper)) {
            override fun onChange(selfChange: Boolean) {
                if (notifiedAt == 0L) notifiedAt = System.nanoTime()
                latch.countDown()
            }
        }
        context.contentResolver.registerContentObserver(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), true, observer)
        val change = async { withTimeout(10_000) { syncer.changes.first { it.added.isNotEmpty() } } }
        val t0 = System.nanoTime()
        val uri = fixture.insert(1, System.currentTimeMillis()).single()
        val inserted = System.nanoTime()
        latch.await(5, TimeUnit.SECONDS)
        val syncMs = measureNanoTime { syncer.sync(whileVisible = true) } / 1e6
        val ev: MediaChange = change.await()
        context.contentResolver.unregisterContentObserver(observer)
        thread.quitSafely()

        val id = ContentUris.parseId(uri)
        assertThat(ev.added).contains(id)
        assertThat(db.mediaDao().byId(id)).isNotNull()
        log(
            "new photo: insert=%.0f ms, observer=%.0f ms after insert, incremental sync=%.0f ms, +debounce 300 ms → ~%.0f ms (target 2000)".format(
                (inserted - t0) / 1e6, (notifiedAt - inserted) / 1e6, syncMs, (notifiedAt - inserted) / 1e6 + 300 + syncMs,
            ),
        )

        // 삭제 → 다음 동기화에서 사라짐
        fixture.delete(listOf(uri))
        val delMs = measureNanoTime { syncer.sync(whileVisible = true) } / 1e6
        assertThat(db.mediaDao().byId(id)).isNull()
        log("delete detected by id diff: %.0f ms".format(delMs))
    }

    /** 대량 생성 시험: 인자 `count`(기본 2000) 장을 넣고 증분 동기화 시간을 잰다. */
    @Test
    fun bulkInsertIncremental(): Unit = runBlocking {
        val n = InstrumentationRegistry.getArguments().getString("count")?.toInt() ?: 2_000
        syncToEnd()
        val insertMs = measureNanoTime { fixture.insert(n, System.currentTimeMillis() - 86_400_000L * 400, stepMs = 600_000L) } / 1e6
        val syncMs = measureNanoTime { syncer.sync(whileVisible = true) } / 1e6
        log("bulk: inserted $n in %.0f ms; incremental sync %.0f ms stats=${syncer.lastStats.value}".format(insertMs, syncMs))
        assertThat(syncer.lastStats.value!!.added).isEqualTo(n)
    }

    /** 위치·움직이는 사진 열은 MediaStore 에 없다 → 다시 동기화해도(전체 재동기화 포함) 내용이 같으면 남아야 한다. */
    @Test
    fun derivedColumnsSurviveResync(): Unit = runBlocking {
        val id = android.content.ContentUris.parseId(fixture.insert(1, System.currentTimeMillis()).single())
        syncToEnd()
        val dao = db.mediaDao()
        db.write {
            dao.setMotion(id, 1, 100L, 200L)
            dao.setLocation(id, 375663000, 1269779000)
        }
        dao.clearSyncStates() // 다음 sync 는 전체 재동기화 → 모든 행 upsert
        syncToEnd()
        val row = dao.byId(id)!!
        log("derived after full resync: motion=${row.motionKind}/${row.motionOffset}/${row.motionLength} lat=${row.latE7} lon=${row.lonE7}")
        assertThat(row.motionKind).isEqualTo(1)
        assertThat(row.motionOffset).isEqualTo(100L)
        assertThat(row.latE7).isEqualTo(375663000)
    }
}
