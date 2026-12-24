package app.potoq.core.download

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.potoq.core.download.db.DownloadDatabase
import app.potoq.core.download.db.FileState
import app.potoq.core.download.engine.BundleInstaller
import app.potoq.core.download.engine.FileFetcher
import app.potoq.core.download.engine.InstallOutcome
import app.potoq.core.download.engine.InstalledMarker
import app.potoq.core.download.engine.ModelDirs
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okio.Buffer
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPOutputStream
import kotlin.random.Random

/**
 * 기기에서 받기 절차 전체를 돌린다: 실제 Room(download.db 와 같은 스키마), 실제 OkHttp 클라이언트(DownloadHttp),
 * 기기 파일 시스템, 루프백 MockWebServer. 이어받기·해시 재시도·네트워크 기록이 기기에서도 맞는지 본다.
 */
@RunWith(AndroidJUnit4::class)
class DownloadOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var server: MockWebServer
    private lateinit var db: DownloadDatabase
    private lateinit var root: File
    private val raw = Random(7).nextBytes(3 * 1024 * 1024)
    private val gz = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(raw) } }.toByteArray()
    private val requests = AtomicInteger()
    private var dropFirst = false

    @Before fun setUp() {
        db = DownloadDatabase.build(context, name = null)
        root = File(context.cacheDir, "download-test-${System.nanoTime()}")
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val n = requests.incrementAndGet()
                val from = request.headers["Range"]?.removePrefix("bytes=")?.removeSuffix("-")?.toIntOrNull()
                if (from != null && request.headers["If-Range"] == ETAG) {
                    return MockResponse.Builder().code(206).addHeader("ETag", ETAG)
                        .addHeader("Content-Range", "bytes $from-${gz.size - 1}/${gz.size}")
                        .body(Buffer().write(gz, from, gz.size - from)).build()
                }
                val builder = MockResponse.Builder().code(200).addHeader("ETag", ETAG).body(Buffer().write(gz))
                if (dropFirst && n == 1) builder.onResponseBody(SocketEffect.ShutdownConnection)
                return builder.build()
            }
        }
        server.start(InetAddress.getByName("127.0.0.1"), 0)
    }

    @After fun tearDown() {
        server.close()
        db.close()
        root.deleteRecursively()
    }

    private fun spec() = BundleSpec(
        "device-test",
        listOf(
            ModelFile(
                path = "t/a.bin",
                size = raw.size.toLong(),
                sha256 = sha(raw),
                urls = listOf("http://127.0.0.1:${server.port}/a.bin.gz"),
                compression = Compression.GZIP,
                compressedSize = gz.size.toLong(),
                compressedSha256 = sha(gz),
            ),
        ),
        setOf("127.0.0.1"),
        requireHttps = false,
    )

    private fun installer() = BundleInstaller(
        ModelDirs(root),
        db.files(),
        FileFetcher(DownloadHttp.client(), DownloadHttp.userAgent("test"), { db.networkLog().insert(it) }),
        freeBytes = { root.apply { mkdirs() }.usableSpace },
        sleep = {},
    )

    @Test fun installsWithRoomAndLogs() = runBlocking<Unit> {
        val outcome = installer().install(spec()) {}
        assertThat(outcome).isInstanceOf(InstallOutcome.Installed::class.java)
        assertThat(File(root, "device-test/t/a.bin").readBytes()).isEqualTo(raw)
        assertThat(InstalledMarker.read(File(root, "device-test"))?.source).isEqualTo("download")
        val log = db.networkLog().observe().first()
        assertThat(log).hasSize(1)
        assertThat(log.single().bytesReceived).isEqualTo(gz.size.toLong())
        assertThat(db.networkLog().observeBytesSent().first()).isGreaterThan(0L)
        assertThat(db.files().forBundle("device-test")).isEmpty()
    }

    @Test fun resumesAfterDropOnDevice() = runBlocking<Unit> {
        dropFirst = true
        val outcome = installer().install(spec()) {}
        assertThat(outcome).isInstanceOf(InstallOutcome.Installed::class.java)
        val results = db.networkLog().observe().first().map { it.result }
        assertThat(results).containsAtLeast("FAILED", "RESUMED")
    }

    @Test fun progressRowSurvivesFailure() = runBlocking<Unit> {
        val broken = spec().let { s -> s.copy(files = s.files.map { it.copy(compressedSha256 = "00".repeat(32)) }) }
        val outcome = installer().install(broken) {}
        assertThat(outcome).isInstanceOf(InstallOutcome.Failed::class.java)
        assertThat(db.files().get("device-test", "t/a.bin")?.state).isEqualTo(FileState.PENDING)
        assertThat(requests.get()).isEqualTo(2)
    }

    private companion object {
        const val ETAG = "\"dev1\""
        fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    }
}
