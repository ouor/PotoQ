package app.potoq.core.media.bench

import android.Manifest
import android.content.ContentUris
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.common.time.Clock
import app.potoq.core.database.PotoqDatabase
import app.potoq.core.database.PotoqDatabases
import app.potoq.core.database.media.MediaTypes
import app.potoq.core.database.media.rawQuery
import app.potoq.core.media.boundary.DecodeRequest
import app.potoq.core.media.boundary.DecodeResult
import app.potoq.core.media.decode.AndroidMediaDecoder
import app.potoq.core.media.motion.MotionPhotos
import app.potoq.core.media.share.PdfBuilder
import app.potoq.core.media.share.ShareFiles
import app.potoq.core.media.store.MediaAccess
import app.potoq.core.media.store.MediaStoreScanner
import app.potoq.core.media.sync.MediaStoreFixture
import app.potoq.core.media.sync.MediaSyncController
import app.potoq.core.media.sync.MediaSyncer
import app.potoq.core.model.MediaKind
import app.potoq.core.model.MediaRef
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 측정(숫자만 로그, 화면·파일 내용 출력 없음). 실제 라이브러리는 읽기만 하고, 쓰는 시험은 Pictures/PotoqTest 합성 파일로 하고 지운다.
 * 결과: logcat 태그 PotoqBench.
 */
@RunWith(AndroidJUnit4::class)
class MediaBenchDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var db: PotoqDatabase
    private lateinit var syncer: MediaSyncer
    private lateinit var motion: MotionPhotos
    private lateinit var decoder: AndroidMediaDecoder
    private lateinit var fixture: MediaStoreFixture
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Before
    fun setUp() {
        PotoqLog.sink = PotoqLog.Sink { _, tag, message, error -> Log.i(tag, message, error) }
        listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION)
            .forEach { instrumentation.uiAutomation.grantRuntimePermission(context.packageName, it) }
        context.deleteDatabase(DB)
        db = PotoqDatabases.build(context, Dispatchers.IO, DB)
        val access = MediaAccess(context)
        syncer = MediaSyncer(db, db.mediaDao(), db.relinkDao(), MediaStoreScanner(context), access, Clock.SYSTEM, scope)
        motion = MotionPhotos(context, db, db.mediaDao())
        decoder = AndroidMediaDecoder(context, MediaSyncController(syncer, access, motion, scope))
        fixture = MediaStoreFixture(context)
        fixture.cleanup()
    }

    @After
    fun tearDown() {
        fixture.cleanup()
        File(context.cacheDir, "share").deleteRecursively()
        File(context.cacheDir, "pdf").deleteRecursively()
        db.close()
        context.deleteDatabase(DB)
    }

    private fun log(msg: String) = Log.i("PotoqBench", msg)

    private suspend fun syncAll() {
        syncer.sync(whileVisible = false)
        syncer.sync(whileVisible = false)
    }

    private suspend fun recent(where: String, limit: Int): List<Long> =
        db.mediaDao().ids(rawQuery("SELECT m.id AS id, m.media_type AS media_type FROM media m WHERE $where ORDER BY m.sort_key DESC LIMIT $limit", emptyList())).map { it.id }

    private fun stats(name: String, ms: List<Double>, fails: Int) {
        if (ms.isEmpty()) {
            log("$name n=0 fails=$fails")
            return
        }
        val s = ms.sorted()
        log("$name n=${s.size} avg=${"%.1f".format(s.average())} p50=${"%.1f".format(s[s.size / 2])} p95=${"%.1f".format(s[(s.size * 95 / 100).coerceAtMost(s.size - 1)])} max=${"%.1f".format(s.last())} fails=$fails")
    }

    @Test
    fun decodeSpeedOnRealLibrary(): Unit = runBlocking {
        syncAll()
        val sets = listOf(
            "jpeg" to recent("m.mime = 'image/jpeg' AND m.is_trashed = 0", 40),
            "heic" to recent("m.mime IN ('image/heic','image/heif') AND m.is_trashed = 0", 40),
            "png" to recent("m.mime = 'image/png' AND m.is_trashed = 0", 20),
        )
        for ((name, ids) in sets) {
            for ((mode, req) in listOf("embed" to DecodeRequest(), "embed+detail1024" to DecodeRequest(detailMaxSide = 1024))) {
                val times = ArrayList<Double>()
                var fails = 0
                for (id in ids) {
                    val t = System.nanoTime()
                    when (val r = decoder.decode(MediaRef(id, MediaKind.IMAGE), req)) {
                        is DecodeResult.Ok -> { times += (System.nanoTime() - t) / 1e6; r.value.close() }
                        else -> fails++
                    }
                }
                stats("decode $name $mode", times, fails)
            }
        }
        val videos = recent("m.media_type = ${MediaTypes.VIDEO} AND m.is_trashed = 0", 10)
        val times = ArrayList<Double>()
        var fails = 0
        for (id in videos) {
            val t = System.nanoTime()
            when (val r = decoder.decodeVideoFrames(MediaRef(id, MediaKind.VIDEO), DecodeRequest())) {
                is DecodeResult.Ok -> { times += (System.nanoTime() - t) / 1e6; r.value.forEach { it.image.close() } }
                else -> fails++
            }
        }
        stats("decode video frames", times, fails)
    }

    @Test
    fun motionScanOnRealLibrary(): Unit = runBlocking {
        syncAll()
        val t = System.nanoTime()
        var checked = 0
        while (true) {
            val n = motion.scanPending(300)
            checked += n
            if (n < 300 || checked >= 3000) break
        }
        val ms = (System.nanoTime() - t) / 1e6
        val dao = db.mediaDao()
        val counts = listOf(0, 1, 2).associateWith { k -> dao.countOf(rawQuery("SELECT COUNT(*) FROM media WHERE motion_kind = $k", emptyList())) }
        log("motion checked=$checked total=${"%.0f".format(ms)}ms perPhoto=${"%.2f".format(if (checked > 0) ms / checked else 0.0)}ms none=${counts[0]} jpegXmp=${counts[1]} heic=${counts[2]}")
        assertThat(checked).isGreaterThan(0)
    }

    /** 100장 PDF 동안 프로세스 메모리(PSS)·네이티브 힙 최대치. 스트리밍 작성기라 장 수와 상관없이 일정해야 한다. */
    @Test
    fun pdfOf100PhotosMemory(): Unit = runBlocking {
        val uris = fixture.insertLarge(100, 4000, 3000)
        val refs = uris.map { MediaRef(ContentUris.parseId(it), MediaKind.IMAGE) }
        val am = context.getSystemService(android.app.ActivityManager::class.java)
        val pid = android.os.Process.myPid()
        fun pssMb() = am.getProcessMemoryInfo(intArrayOf(pid))[0].totalPss / 1024
        fun nativeMb() = android.os.Debug.getNativeHeapAllocatedSize() / (1024 * 1024)
        System.gc()
        val baseline = pssMb()
        var peakPss = baseline
        var peakNative = nativeMb()
        val pssAt = HashMap<Int, Int>()
        val t = System.nanoTime()
        val file = PdfBuilder(context).build("mem", refs) { page ->
            if (page % 5 == 0) {
                val p = pssMb()
                peakPss = maxOf(peakPss, p)
                peakNative = maxOf(peakNative, nativeMb())
                if (page % 25 == 0) pssAt[page] = p
            }
        }
        val ms = (System.nanoTime() - t) / 1e6
        val meminfo = InstrumentationRegistry.getInstrumentation().uiAutomation
            .executeShellCommand("dumpsys meminfo $pid").let { pfd ->
                android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().readText()
            }
        val total = Regex("""TOTAL PSS:\s+(\d+)""").find(meminfo)?.groupValues?.get(1) ?: Regex("""TOTAL\s+(\d+)""").find(meminfo)?.groupValues?.get(1)
        log("pdf100 pages=100 src=4000x3000 time=${"%.0f".format(ms)}ms size=${file.length() / 1024}KB baselinePss=${baseline}MB peakPss=${peakPss}MB peakNative=${peakNative}MB pssAt=$pssAt dumpsysTotalPssKB=$total")
        // 페이지가 쌓여도 늘지 않아야 한다: 25장째와 100장째 차이가 작다.
        assertThat((pssAt[100] ?: 0) - (pssAt[25] ?: 0)).isLessThan(80)
        assertThat(peakPss - baseline).isLessThan(400)
    }

    @Test
    fun pdfOf60PhotosAndLocationStrip(): Unit = runBlocking {
        val uris = fixture.insertLarge(60, 4000, 3000, gps = true)
        val refs = uris.map { MediaRef(ContentUris.parseId(it), MediaKind.IMAGE) }

        val pdf = PdfBuilder(context)
        val t = System.nanoTime()
        val file = pdf.build("bench", refs) {}
        val ms = (System.nanoTime() - t) / 1e6
        log("pdf pages=60 src=4000x3000 time=${"%.0f".format(ms)}ms size=${file.length() / 1024}KB")
        assertThat(ms).isLessThan(10_000.0)

        val share = ShareFiles(context)
        val t2 = System.nanoTime()
        share.prepare(7L, refs.take(20), stripLocation = true)
        val ms2 = (System.nanoTime() - t2) / 1e6
        val copies = File(context.cacheDir, "share/7").listFiles().orEmpty()
        val withGps = copies.count { ExifInterface(it).latLong != null }
        val origGps = context.contentResolver.openInputStream(android.provider.MediaStore.setRequireOriginal(uris[0]))!!.use { ExifInterface(it).latLong != null }
        log("strip n=20 time=${"%.0f".format(ms2)}ms perPhoto=${"%.1f".format(ms2 / 20)}ms copies=${copies.size} copiesWithGps=$withGps originalStillHasGps=$origGps")
        assertThat(copies.size).isEqualTo(20)
        assertThat(withGps).isEqualTo(0)
        assertThat(origGps).isTrue()
    }

    private companion object {
        const val DB = "bench-test.db"
    }
}
