package app.potoq.core.download.engine

import app.potoq.core.download.InstallFailure
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BundleInstallerTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private val dao = MemoryFileDao()
    private val recorder = MemoryRecorder()
    private val a = TestAsset("siglip2/a.bin", 300_000, 1)
    private val b = TestAsset("ocr/b.bin", 120_000, 2)
    private lateinit var dirs: ModelDirs
    private var free = Long.MAX_VALUE
    private val sleeps = mutableListOf<Long>()

    /** 경로별 응답 규칙. 기본은 정상(Range 지원). */
    private val behaviors = mutableMapOf<String, (RecordedRequest, ByteArray) -> MockResponse>()

    private fun installer() = BundleInstaller(
        dirs,
        dao,
        FileFetcher(OkHttpClient.Builder().followRedirects(false).build(), "Potoq/test", recorder),
        freeBytes = { free },
        sleep = { sleeps += it },
    )

    @Before fun start() {
        dirs = ModelDirs(tmp.newFolder("models"))
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                val asset = listOf(a, b).first { path.endsWith(it.path.substringAfterLast('/') + ".gz") }
                return behaviors[path]?.invoke(request, asset.gz) ?: serve(request, asset.gz)
            }
        }
        server.start()
    }

    @After fun stop() = server.close()

    private fun url(asset: TestAsset) = server.url("/" + asset.path.substringAfterLast('/') + ".gz").toString()

    private fun spec() = spec(server.hostName, a.modelFile(url(a)), b.modelFile(url(b)))

    @Test fun installsAndWritesMarker() = runTest {
        val progress = mutableListOf<InstallProgress>()
        val outcome = installer().install(spec()) { progress += it }
        assertThat(outcome).isInstanceOf(InstallOutcome.Installed::class.java)
        val root = dirs.bundle("test-bundle")
        assertThat(File(root, a.path).readBytes()).isEqualTo(a.raw)
        assertThat(File(root, b.path).readBytes()).isEqualTo(b.raw)
        assertThat(installer().installed(spec())?.source).isEqualTo(InstalledMarker.SOURCE_DOWNLOAD)
        assertThat(dirs.staging.exists()).isFalse()
        assertThat(dao.rows).isEmpty()
        val last = progress.filterIsInstance<InstallProgress.Downloading>().last()
        assertThat(last.bytesDone).isEqualTo(spec().downloadBytes)
    }

    @Test fun resumesAfterDropWithRetry() = runTest {
        var first = true
        behaviors["/a.bin.gz"] = { req, gz ->
            if (first) {
                first = false
                MockResponse.Builder().code(200).addHeader("ETag", "\"a1\"").body(Buffer().write(gz))
                    .onResponseBody(SocketEffect.ShutdownConnection).build()
            } else {
                serve(req, gz)
            }
        }
        val outcome = installer().install(spec()) {}
        assertThat(outcome).isInstanceOf(InstallOutcome.Installed::class.java)
        assertThat(sleeps).containsExactly(2_000L)
        assertThat(recorder.entries.map { it.result }).contains("RESUMED")
    }

    @Test fun givesUpAfterThreeRetriesAndKeepsPart() = runTest {
        behaviors["/a.bin.gz"] = { _, _ -> MockResponse.Builder().code(503).build() }
        val outcome = installer().install(spec()) {}
        assertThat((outcome as InstallOutcome.Failed).reason).isEqualTo(InstallFailure.NETWORK)
        assertThat(sleeps).containsExactly(2_000L, 4_000L, 8_000L).inOrder()
    }

    @Test fun corruptedTwiceFails() = runTest {
        val bad = spec(server.hostName, a.modelFile(url(a), compressedSha = "00".repeat(32)))
        val outcome = installer().install(bad) {}
        assertThat((outcome as InstallOutcome.Failed).reason).isEqualTo(InstallFailure.CORRUPTED)
        assertThat(server.requestCount).isEqualTo(2)
        assertThat(dirs.bundle("test-bundle").exists()).isFalse()
    }

    @Test fun corruptedOnceThenGoodInstalls() = runTest {
        var first = true
        behaviors["/a.bin.gz"] = { req, gz ->
            if (first) {
                first = false
                val broken = gz.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
                MockResponse.Builder().code(200).addHeader("ETag", "\"a1\"").body(Buffer().write(broken)).build()
            } else {
                serve(req, gz)
            }
        }
        assertThat(installer().install(spec()) {}).isInstanceOf(InstallOutcome.Installed::class.java)
    }

    @Test fun notEnoughSpace() = runTest {
        free = 10
        val outcome = installer().install(spec()) {}
        assertThat((outcome as InstallOutcome.Failed).reason).isEqualTo(InstallFailure.STORAGE_FULL)
        assertThat(server.requestCount).isEqualTo(0)
    }

    @Test fun commitReplacesOldInstallAtomically() = runTest {
        installer().install(spec()) {}
        val again = installer()
        again.clear(spec())
        assertThat(again.installed(spec())).isNull()
        assertThat(again.install(spec()) {}).isInstanceOf(InstallOutcome.Installed::class.java)
    }

    @Test fun manifestChangeInvalidatesInstall() = runTest {
        installer().install(spec()) {}
        val changed = spec().copy(files = spec().files.map { it.copy(sha256 = "ff".repeat(32)) })
        assertThat(installer().installed(changed)).isNull()
    }

    @Test fun markerRecordsVerifiedManifestHash() = runTest {
        installer().install(spec()) {}
        assertThat(installer().installed(spec())?.manifestSha256).isEqualTo(spec().manifestSha256())
    }

    /** 해시를 남기기 전 설치본: 파일이 지금 manifest 와 맞으면 그대로 쓰고 해시를 채운다. */
    @Test fun legacyMarkerWithoutHashIsAdoptedOnce() = runTest {
        installer().install(spec()) {}
        val marker = File(dirs.bundle("test-bundle"), InstalledMarker.FILE)
        marker.writeText("""{"bundleId":"test-bundle","source":"download","installedAt":5}""")
        val adopted = installer().installed(spec())
        assertThat(adopted?.manifestSha256).isEqualTo(spec().manifestSha256())
        assertThat(adopted?.installedAt).isEqualTo(5)
        assertThat(marker.readText()).contains(spec().manifestSha256())
    }

    @Test fun legacyMarkerWithChangedFileIsNotInstalled() = runTest {
        installer().install(spec()) {}
        val root = dirs.bundle("test-bundle")
        File(root, InstalledMarker.FILE).writeText("""{"bundleId":"test-bundle","source":"download","installedAt":5}""")
        File(root, a.path).writeBytes(ByteArray(a.raw.size))
        assertThat(installer().installed(spec())).isNull()
        File(root, b.path).delete()
        assertThat(installer().installed(spec())).isNull()
    }

    private fun serve(request: RecordedRequest, gz: ByteArray): MockResponse {
        val range = request.headers["Range"]?.removePrefix("bytes=")?.removeSuffix("-")?.toIntOrNull()
        return if (range != null && request.headers["If-Range"] != null) {
            MockResponse.Builder().code(206).addHeader("ETag", "\"a1\"")
                .addHeader("Content-Range", "bytes $range-${gz.size - 1}/${gz.size}")
                .body(Buffer().write(gz, range, gz.size - range)).build()
        } else {
            MockResponse.Builder().code(200).addHeader("ETag", "\"a1\"").body(Buffer().write(gz)).build()
        }
    }
}
