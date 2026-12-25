package app.potoq.core.download.engine

import app.potoq.core.download.db.SentHeaderCodec
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileFetcherTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private val recorder = MemoryRecorder()
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()
    private val fetcher by lazy { FileFetcher(client, "Potoq/test", recorder) }
    private val body = ByteArray(200_000) { (it % 251).toByte() }

    @Before fun start() {
        server = MockWebServer().apply { start() }
    }

    @After fun stop() = server.close()

    private val url get() = server.url("/a.bin").toString()
    private val spec get() = spec(server.hostName)

    private fun full(etag: String? = "\"v1\"") = MockResponse.Builder().code(200).body(Buffer().write(body))
        .apply { etag?.let { addHeader("ETag", it) } }.build()

    private fun partial(from: Int, total: Int = body.size) = MockResponse.Builder().code(206)
        .addHeader("ETag", "\"v1\"")
        .addHeader("Content-Range", "bytes $from-${body.size - 1}/$total")
        .body(Buffer().write(body, from, body.size - from)).build()

    @Test fun downloadsWholeFileAndLogs() = runTest {
        server.enqueue(full())
        val part = tmp.newFile("a.part").apply { delete() }
        var etag: String? = null
        val result = fetcher.fetch(spec, url, body.size.toLong(), part, null, { etag = it }, {})
        assertThat(result).isEqualTo(FetchResult.Complete("\"v1\""))
        assertThat(part.readBytes()).isEqualTo(body)
        assertThat(etag).isEqualTo("\"v1\"")
        assertThat(recorder.entries.single().bytesReceived).isEqualTo(body.size.toLong())
        assertThat(recorder.entries.single().result).isEqualTo("COMPLETED")
        assertThat(recorder.entries.single().bytesSent).isGreaterThan(0L)
    }

    /** S2-44: 기록된 헤더 = 서버가 받은 헤더(순서까지), 보낸 바이트 = 그 요청 줄 + 헤더를 센 값. */
    @Test fun logsHeadersExactlyAsSent() = runTest {
        val part = tmp.newFile("a.part").apply { writeBytes(body.copyOf(50_000)) }
        server.enqueue(partial(50_000))
        fetcher.fetch(spec, url, body.size.toLong(), part, "\"v1\"", {}, {})
        val got = server.takeRequest()
        val entry = recorder.entries.single()
        val logged = SentHeaderCodec.decode(entry.requestHeaders)
        assertThat(logged.map { it.first }).containsExactlyElementsIn(got.headers.names().toList())
        assertThat(logged).containsAtLeast("User-Agent" to "Potoq/test", "Range" to "bytes=50000-", "If-Range" to "\"v1\"")
        assertThat(logged.map { it.first.lowercase() }).containsAtLeast("host", "accept-encoding")
        assertThat(logged.map { it.first.lowercase() }).containsNoneOf("cookie", "authorization")
        val line = "GET /a.bin HTTP/1.1\r\n".length
        val headers = got.headers.sumOf { (n, v) -> n.length + 2 + v.length + 2 }
        assertThat(entry.bytesSent).isEqualTo((line + headers + 2).toLong())
    }

    @Test fun credentialHeaderValuesAreHidden() {
        val request = okhttp3.Request.Builder().url(url)
            .header("Authorization", "Bearer secret").header("Cookie", "a=b").header("User-Agent", "Potoq/test").build()
        assertThat(FileFetcher.redactedHeaders(request)).containsExactly(
            "Authorization" to "(hidden)", "Cookie" to "(hidden)", "User-Agent" to "Potoq/test",
        ).inOrder()
        assertThat(FileFetcher.requestBytes(request)).isGreaterThan("Bearer secret".length.toLong())
    }

    @Test fun nothingSentMeansZeroBytesAndNoHeaders() = runTest {
        val port = server.port
        server.close()
        val part = tmp.newFile("a.part").apply { delete() }
        fetcher.fetch(spec, "http://${server.hostName}:$port/a.bin", body.size.toLong(), part, null, {}, {})
        assertThat(recorder.entries).isNotEmpty()
        recorder.entries.forEach {
            assertThat(it.bytesSent).isEqualTo(0L)
            assertThat(it.requestHeaders).isEmpty()
            assertThat(it.requestLine).isEmpty()
            assertThat(it.url).endsWith("/a.bin")
        }
    }

    @Test fun headerCodecRoundTrips() {
        val headers = listOf("Range" to "bytes=0-", "If-Range" to "\"a: b\"", "X-Empty" to "")
        assertThat(SentHeaderCodec.decode(SentHeaderCodec.encode(headers))).isEqualTo(headers)
        assertThat(SentHeaderCodec.decode("")).isEmpty()
    }

    @Test fun resumesWith206AndIfRange() = runTest {
        val part = tmp.newFile("a.part").apply { writeBytes(body.copyOf(50_000)) }
        server.enqueue(partial(50_000))
        val result = fetcher.fetch(spec, url, body.size.toLong(), part, "\"v1\"", {}, {})
        assertThat(result).isInstanceOf(FetchResult.Complete::class.java)
        assertThat(part.readBytes()).isEqualTo(body)
        val request = server.takeRequest()
        assertThat(request.headers["Range"]).isEqualTo("bytes=50000-")
        assertThat(request.headers["If-Range"]).isEqualTo("\"v1\"")
        assertThat(recorder.entries.single().result).isEqualTo("RESUMED")
    }

    @Test fun weakEtagRestartsFromZero() = runTest {
        val part = tmp.newFile("a.part").apply { writeBytes(body.copyOf(50_000)) }
        server.enqueue(full())
        fetcher.fetch(spec, url, body.size.toLong(), part, "W/\"v1\"", {}, {})
        assertThat(server.takeRequest().headers["Range"]).isNull()
        assertThat(part.readBytes()).isEqualTo(body)
    }

    @Test fun status200OnResumeReplacesPart() = runTest {
        val part = tmp.newFile("a.part").apply { writeBytes(ByteArray(50_000) { 7 }) }
        server.enqueue(full())
        fetcher.fetch(spec, url, body.size.toLong(), part, "\"v1\"", {}, {})
        assertThat(part.readBytes()).isEqualTo(body)
    }

    @Test fun mismatchedContentRangeRestartsOnce() = runTest {
        val part = tmp.newFile("a.part").apply { writeBytes(body.copyOf(50_000)) }
        server.enqueue(partial(40_000))
        server.enqueue(full())
        val result = fetcher.fetch(spec, url, body.size.toLong(), part, "\"v1\"", {}, {})
        assertThat(result).isInstanceOf(FetchResult.Complete::class.java)
        assertThat(part.readBytes()).isEqualTo(body)
        assertThat(server.takeRequest().headers["Range"]).isEqualTo("bytes=50000-")
        assertThat(server.takeRequest().headers["Range"]).isNull()
    }

    @Test fun status416CompletesOnlyWhenSizeMatches() = runTest {
        val part = tmp.newFile("a.part").apply { writeBytes(body) }
        // 받은 크기 = 전체 크기면 Range 를 보내지 않는다: 길이 초과가 아니므로 416 경로를 직접 시험한다.
        part.writeBytes(body)
        server.enqueue(MockResponse.Builder().code(416).addHeader("Content-Range", "bytes */${body.size}").build())
        val result = fetcher.fetch(spec, url, body.size.toLong(), part, "\"v1\"", {}, {})
        assertThat(result).isInstanceOf(FetchResult.Complete::class.java)
    }

    @Test fun htmlIsRejected() = runTest {
        server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Type", "text/html; charset=utf-8").body("<html>login</html>").build())
        val result = fetcher.fetch(spec, url, body.size.toLong(), tmp.newFile("a.part"), null, {}, {})
        assertThat((result as FetchResult.Failed).failure).isEqualTo(FetchFailure.NOT_BINARY)
    }

    @Test fun redirectToUnknownHostIsRejected() = runTest {
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "http://evil.example/a.bin").build())
        val result = fetcher.fetch(spec, url, body.size.toLong(), tmp.newFile("a.part"), null, {}, {})
        assertThat((result as FetchResult.Failed).failure).isEqualTo(FetchFailure.HOST_NOT_ALLOWED)
        assertThat(recorder.entries.single().httpStatus).isEqualTo(302)
    }

    @Test fun redirectIsFollowedAndEachHopLogged() = runTest {
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "/signed/a.bin?token=secret").build())
        server.enqueue(full())
        val part = tmp.newFile("a.part").apply { delete() }
        val result = fetcher.fetch(spec, url, body.size.toLong(), part, null, {}, {})
        assertThat(result).isInstanceOf(FetchResult.Complete::class.java)
        assertThat(recorder.entries.map { it.httpStatus }).containsExactly(302, 200).inOrder()
        assertThat(recorder.entries.none { "secret" in it.path }).isTrue()
    }

    /** 2B-20: 요청 줄·주소는 쿼리를 가려 남기고, 보낸 바이트는 서버가 받은 실제 요청 줄(쿼리 포함) + 헤더와 같다. */
    @Test fun logsRequestLineAndUrlWithQueryHidden() = runTest {
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "/signed/a.bin?token=secret").build())
        server.enqueue(full())
        fetcher.fetch(spec, url, body.size.toLong(), tmp.newFile("a.part").apply { delete() }, null, {}, {})
        val sent = listOf(server.takeRequest(), server.takeRequest())
        val (first, second) = recorder.entries
        assertThat(first.requestLine).isEqualTo("GET /a.bin HTTP/1.1")
        assertThat(first.url).isEqualTo("http://${server.hostName}:${server.port}/a.bin")
        assertThat(second.requestLine).isEqualTo("GET /signed/a.bin?(hidden) HTTP/1.1")
        assertThat(second.url).isEqualTo("http://${server.hostName}:${server.port}/signed/a.bin?(hidden)")
        recorder.entries.zip(sent).forEach { (entry, got) ->
            assertThat(entry.url + entry.requestLine + entry.requestHeaders).doesNotContain("secret")
            val line = "${got.method} ${got.target} HTTP/1.1\r\n".length
            val headers = got.headers.sumOf { (n, v) -> n.length + 2 + v.length + 2 }
            assertThat(entry.bytesSent).isEqualTo((line + headers + 2).toLong())
        }
    }

    @Test fun shownUrlKeepsOnlyNonDefaultPort() {
        assertThat(FileFetcher.shownUrl(okhttp3.HttpUrl.Builder().scheme("https").host("github.com").addPathSegments("o/p/x.gz").build()))
            .isEqualTo("https://github.com/o/p/x.gz")
        assertThat(FileFetcher.shownUrl(okhttp3.HttpUrl.Builder().scheme("https").host("h").port(8443).addPathSegment("x").query("a=b").build()))
            .isEqualTo("https://h:8443/x?(hidden)")
    }

    /** 기록의 요청 줄과 보낸 바이트가 실제 글자와 같으려면 받기 클라이언트가 HTTP/1.1 만 써야 한다. */
    @Test fun downloadClientSpeaksOnlyHttp11() {
        assertThat(app.potoq.core.download.DownloadHttp.client().protocols).containsExactly(okhttp3.Protocol.HTTP_1_1)
    }

    @Test fun httpsRequiredRejectsHttp() = runTest {
        val strict = spec.copy(requireHttps = true)
        val result = fetcher.fetch(strict, url, body.size.toLong(), tmp.newFile("a.part"), null, {}, {})
        assertThat((result as FetchResult.Failed).failure).isEqualTo(FetchFailure.HOST_NOT_ALLOWED)
        assertThat(server.requestCount).isEqualTo(0)
    }

    @Test fun dropMidBodyKeepsPartAndEtag() = runTest {
        server.enqueue(
            MockResponse.Builder().code(200).addHeader("ETag", "\"v1\"").body(Buffer().write(body))
                .onResponseBody(SocketEffect.ShutdownConnection).build(),
        )
        val part = tmp.newFile("a.part").apply { delete() }
        var etag: String? = null
        val result = fetcher.fetch(spec, url, body.size.toLong(), part, null, { etag = it }, {})
        assertThat((result as FetchResult.Failed).failure).isEqualTo(FetchFailure.TRANSIENT)
        assertThat(etag).isEqualTo("\"v1\"")
        assertThat(recorder.entries.single().result).isEqualTo("FAILED")
    }

    @Test fun serverErrorIsTransient() = runTest {
        server.enqueue(MockResponse.Builder().code(503).build())
        val result = fetcher.fetch(spec, url, body.size.toLong(), tmp.newFile("a.part"), null, {}, {})
        assertThat((result as FetchResult.Failed).failure).isEqualTo(FetchFailure.TRANSIENT)
    }
}
