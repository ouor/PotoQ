package app.potoq.core.download.engine

import app.potoq.core.download.BundleSpec
import app.potoq.core.download.DownloadHttp
import app.potoq.core.download.NetworkLogRecord
import app.potoq.core.download.db.NetworkLogEntity
import app.potoq.core.download.db.SentHeaderCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** 요청 한 번마다 네트워크 사용 기록을 남긴다(X-09). */
internal fun interface NetworkRecorder {
    suspend fun record(entry: NetworkLogEntity)
}

internal enum class FetchFailure {
    /** 연결 끊김·시간 초과·5xx/408/429: 다시 시도하면 될 수 있다. */
    TRANSIENT,
    HOST_NOT_ALLOWED,
    /** 4xx 등 다시 해도 안 되는 응답. */
    SERVER,
    /** HTML(오류·로그인 페이지)이 왔다. */
    NOT_BINARY,
    /** 서버가 말하는 크기가 manifest 와 계속 다르다. */
    SIZE_MISMATCH,
    /** 디스크에 쓰지 못했다. */
    STORAGE,
}

internal sealed interface FetchResult {
    data class Complete(val etag: String?) : FetchResult
    data class Failed(val failure: FetchFailure, val detail: String) : FetchResult
}

/**
 * 파일 하나를 `.part` 로 받는다(ARCHITECTURE 2.8 "받기 절차" 2). 이어받기 규칙(pocketpal-ai `DownloadEngine` 동작 참고):
 * - `Range: bytes=<받은 크기>-` + `If-Range: <강한 ETag>`. 약한(`W/`)·없는 ETag 면 이어받지 않고 처음부터.
 * - 206: `Content-Range` 시작 = 받은 크기, 전체 = manifest 크기일 때만 이어 붙인다. 아니면 처음부터(한 번).
 * - 200: 기존 부분을 버리고 처음부터. 416: 이미 받은 크기 = manifest 크기일 때만 완료.
 * - `Content-Type: text/html` 은 실패. 리다이렉트는 직접 따라가며 홉마다 HTTPS·허용 호스트를 검사한다.
 * - 이어받을 때마다 원래 주소부터 요청한다(GitHub 서명 주소는 만료된다).
 *
 * 모든 소켓은 [DownloadHttp.tagged] 안에서 연다(디버그 StrictMode 검사 통과).
 */
internal class FileFetcher(
    client: OkHttpClient,
    private val userAgent: String,
    private val recorder: NetworkRecorder,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** 같은 연결 풀을 쓰되, 실제로 보내는 요청을 [SentRequest] 에 남기는 네트워크 인터셉터를 붙인다. */
    private val client: OkHttpClient = client.newBuilder().addNetworkInterceptor(CaptureSent).build()

    private sealed interface Attempt {
        data class Done(val etag: String?) : Attempt
        data object Restart : Attempt
        data class Fail(val failure: FetchFailure, val detail: String) : Attempt
    }

    suspend fun fetch(
        spec: BundleSpec,
        url: String,
        expectedSize: Long,
        part: File,
        etag: String?,
        onValidators: suspend (etag: String?) -> Unit,
        onProgress: (bytesInPart: Long) -> Unit,
    ): FetchResult {
        var currentEtag = etag
        var restarted = false
        while (true) {
            var offset = if (part.exists()) part.length() else 0L
            val resumable = currentEtag != null && !currentEtag.startsWith("W/")
            if (offset > 0 && (!resumable || offset > expectedSize)) {
                part.delete()
                offset = 0
            }
            val ifRange = currentEtag.takeIf { offset > 0 }
            when (val attempt = attempt(spec, url, expectedSize, part, offset, ifRange, onValidators, onProgress)) {
                is Attempt.Done -> return FetchResult.Complete(attempt.etag)
                is Attempt.Fail -> return FetchResult.Failed(attempt.failure, attempt.detail)
                Attempt.Restart -> {
                    part.delete()
                    if (restarted) return FetchResult.Failed(FetchFailure.SIZE_MISMATCH, "server range/size keeps changing")
                    restarted = true
                    currentEtag = null
                    onValidators(null)
                }
            }
        }
    }

    private suspend fun attempt(
        spec: BundleSpec,
        startUrl: String,
        expectedSize: Long,
        part: File,
        offset: Long,
        ifRange: String?,
        onValidators: suspend (String?) -> Unit,
        onProgress: (Long) -> Unit,
    ): Attempt {
        var url = startUrl.toHttpUrlOrNull() ?: return Attempt.Fail(FetchFailure.SERVER, "bad url")
        repeat(MAX_REDIRECTS + 1) {
            if (!allowed(spec, url)) return Attempt.Fail(FetchFailure.HOST_NOT_ALLOWED, url.host)
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                // 투명 gzip 을 끈다: 바이트 범위가 압축 전 기준이어야 이어받기가 맞는다.
                .header("Accept-Encoding", "identity")
                .apply {
                    if (offset > 0) {
                        header("Range", "bytes=$offset-")
                        ifRange?.let { header("If-Range", it) }
                    }
                }
                .build()
            val outcome = exchange(request, expectedSize, part, offset, onValidators, onProgress)
            recorder.record(outcome.log)
            when (val next = outcome.next) {
                is Next.Redirect -> url = next.url
                is Next.Finished -> return next.attempt
            }
        }
        return Attempt.Fail(FetchFailure.SERVER, "too many redirects")
    }

    private sealed interface Next {
        data class Redirect(val url: HttpUrl) : Next
        data class Finished(val attempt: Attempt) : Next
    }

    private class Outcome(val next: Next, val log: NetworkLogEntity)

    private class Handled(val next: Next, val result: String)

    /** 요청 하나를 보내고 끝까지 처리한다. 블로킹 구간은 한 IO 스레드에서(소켓 태그 유지). */
    private suspend fun exchange(
        request: Request,
        expectedSize: Long,
        part: File,
        offset: Long,
        onValidators: suspend (String?) -> Unit,
        onProgress: (Long) -> Unit,
    ): Outcome = coroutineScope {
        val sentRequest = SentRequest()
        val call = client.newCall(request.newBuilder().tag(SentRequest::class.java, sentRequest).build())
        val watcher = launch { try { awaitCancellation() } finally { call.cancel() } }
        val started = clock()
        var status: Int? = null
        var received = 0L
        // 200 응답의 새 검증자. 본문 도중에 끊겨도 저장해야 다음에 이어받는다.
        var newEtag: String? = null
        var etagSeen = false
        suspend fun saveEtag() {
            if (etagSeen) withContext(NonCancellable) { onValidators(newEtag) }
        }
        fun log(result: String) = NetworkLogEntity(
            ts = started,
            purpose = NetworkLogRecord.PURPOSE_MODEL_DOWNLOAD,
            host = request.url.host,
            path = request.url.encodedPath,
            bytesReceived = received,
            bytesSent = sentRequest.bytes,
            httpStatus = status,
            result = result,
            durationMs = clock() - started,
            requestHeaders = SentHeaderCodec.encode(sentRequest.headers),
            url = shownUrl(request.url),
            requestLine = sentRequest.requestLine,
        )
        try {
            val handled = withContext(Dispatchers.IO) {
                DownloadHttp.tagged {
                    call.execute().use { response ->
                        status = response.code
                        handle(response, request, expectedSize, part, offset, onProgress, { received += it }) {
                            newEtag = it
                            etagSeen = true
                        }
                    }
                }
            }
            saveEtag()
            Outcome(handled.next, log(handled.result))
        } catch (e: CancellationException) {
            saveEtag()
            withContext(NonCancellable) { recorder.record(log(NetworkLogRecord.CANCELLED)) }
            throw e
        } catch (e: StorageException) {
            saveEtag()
            Outcome(Next.Finished(Attempt.Fail(FetchFailure.STORAGE, e.message.orEmpty())), log(NetworkLogRecord.FAILED))
        } catch (e: IOException) {
            saveEtag()
            currentCoroutineContext().ensureActive()
            Outcome(Next.Finished(Attempt.Fail(FetchFailure.TRANSIENT, e.toString())), log(NetworkLogRecord.FAILED))
        } finally {
            watcher.cancel()
        }
    }

    private fun handle(
        response: Response,
        request: Request,
        expectedSize: Long,
        part: File,
        offset: Long,
        onProgress: (Long) -> Unit,
        onBytes: (Int) -> Unit,
        onEtag: (String?) -> Unit,
    ): Handled {
        val code = response.code
        fun failed(attempt: Attempt) = Handled(Next.Finished(attempt), NetworkLogRecord.FAILED)
        if (code in 300..399) {
            val location = response.header("Location")?.let { request.url.resolve(it) }
                ?: return failed(Attempt.Fail(FetchFailure.SERVER, "redirect without location"))
            return Handled(Next.Redirect(location), NetworkLogRecord.COMPLETED)
        }
        if (code in 200..299 && response.header("Content-Type").orEmpty().startsWith("text/html", ignoreCase = true)) {
            return failed(Attempt.Fail(FetchFailure.NOT_BINARY, "text/html"))
        }
        return when (code) {
            200 -> {
                val etag = strongEtag(response)
                onEtag(etag)
                write(response, part, append = false, start = 0, onProgress, onBytes)
                Handled(Next.Finished(checkLength(part, expectedSize, etag)), NetworkLogRecord.COMPLETED)
            }
            206 -> {
                val range = CONTENT_RANGE.find(response.header("Content-Range").orEmpty())
                val start = range?.groupValues?.get(1)?.toLongOrNull()
                val total = range?.groupValues?.get(3)?.toLongOrNull()
                if (start != offset || total != expectedSize) return failed(Attempt.Restart)
                write(response, part, append = true, start = offset, onProgress, onBytes)
                Handled(Next.Finished(checkLength(part, expectedSize, request.header("If-Range"))), NetworkLogRecord.RESUMED)
            }
            416 -> if (offset == expectedSize) {
                Handled(Next.Finished(Attempt.Done(request.header("If-Range"))), NetworkLogRecord.COMPLETED)
            } else {
                failed(Attempt.Restart)
            }
            408, 429, in 500..599 -> failed(Attempt.Fail(FetchFailure.TRANSIENT, "http $code"))
            else -> failed(Attempt.Fail(FetchFailure.SERVER, "http $code"))
        }
    }

    private fun checkLength(part: File, expectedSize: Long, etag: String?): Attempt {
        val length = part.length()
        return when {
            length == expectedSize -> Attempt.Done(etag)
            length > expectedSize -> Attempt.Restart
            // 본문이 일찍 끝났다(연결 끊김과 같다). 받은 부분은 남겨 이어받는다.
            else -> Attempt.Fail(FetchFailure.TRANSIENT, "short body $length/$expectedSize")
        }
    }

    private fun write(
        response: Response,
        part: File,
        append: Boolean,
        start: Long,
        onProgress: (Long) -> Unit,
        onBytes: (Int) -> Unit,
    ) {
        part.parentFile?.mkdirs()
        val out = try {
            FileOutputStream(part, append)
        } catch (e: IOException) {
            throw StorageException(e)
        }
        out.use { sink ->
            val input = response.body.byteStream()
            val buffer = ByteArray(BUFFER_SIZE)
            var written = start
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                try {
                    sink.write(buffer, 0, n)
                } catch (e: IOException) {
                    throw StorageException(e)
                }
                written += n
                onBytes(n)
                onProgress(written)
            }
        }
    }

    private class StorageException(cause: IOException) : IOException(cause.message, cause)

    private fun allowed(spec: BundleSpec, url: HttpUrl): Boolean =
        (url.isHttps || !spec.requireHttps) && url.host in spec.allowedHosts

    companion object {
        const val MAX_REDIRECTS = 5
        private const val BUFFER_SIZE = 64 * 1024
        private val CONTENT_RANGE = Regex("""bytes (\d+)-(\d+)/(\d+|\*)""")

        fun strongEtag(response: Response): String? = response.header("ETag")?.takeUnless { it.startsWith("W/") }

        /**
         * 보낸 바이트 = 요청 줄 + 헤더 + 빈 줄의 HTTP/1.1 글자 수(본문 없음). [request] 는 네트워크 인터셉터가 본
         * 최종 요청이어야 한다. 클라이언트가 HTTP/1.1 만 쓰므로(DownloadHttp) 이것이 TLS 안으로 쓴 바이트와 같다.
         * TLS 레코드·핸드셰이크와 TCP/IP 머리는 들어가지 않는다(HTTP 수준).
         */
        fun requestBytes(request: Request): Long {
            val target = request.url.encodedPath + (request.url.encodedQuery?.let { "?$it" } ?: "")
            var total = "${request.method} $target HTTP/1.1\r\n".utf8Size()
            for (i in 0 until request.headers.size) {
                total += request.headers.name(i).utf8Size() + 2 + request.headers.value(i).utf8Size() + 2
            }
            return total + 2
        }

        /** 기록용 요청 줄. 쿼리(서명된 임시 주소의 토큰)는 [NetworkLogRecord.HIDDEN] 으로 바꾼다. 바이트는 [requestBytes] 가 실제 값으로 센다. */
        fun requestLine(request: Request): String = "${request.method} ${shownTarget(request.url)} HTTP/1.1"

        /** 기록용 전체 주소(`https://호스트/경로`), 쿼리는 [requestLine] 과 같이 가린다. 기본 포트가 아니면 포트를 붙인다. */
        fun shownUrl(url: HttpUrl): String {
            val port = if (url.port == HttpUrl.defaultPort(url.scheme)) "" else ":${url.port}"
            return "${url.scheme}://${url.host}$port${shownTarget(url)}"
        }

        private fun shownTarget(url: HttpUrl): String = url.encodedPath + (url.encodedQuery?.let { "?" + NetworkLogRecord.HIDDEN } ?: "")

        /** 값을 남기면 안 되는 헤더(이름은 남긴다). 지금 받기는 이런 헤더를 보내지 않는다. */
        private val CREDENTIAL_HEADERS = setOf("authorization", "proxy-authorization", "cookie")

        fun redactedHeaders(request: Request): List<Pair<String, String>> =
            (0 until request.headers.size).map { i ->
                val name = request.headers.name(i)
                name to if (name.lowercase() in CREDENTIAL_HEADERS) NetworkLogRecord.HIDDEN else request.headers.value(i)
            }

        private fun String.utf8Size(): Long = toByteArray(Charsets.UTF_8).size.toLong()
    }
}

/** 실제로 보낸 요청(마지막 시도). 보내기 전에 끊기면 비어 있고 0 바이트다. */
internal class SentRequest {
    @Volatile var headers: List<Pair<String, String>> = emptyList()
    @Volatile var bytes: Long = 0
    @Volatile var requestLine: String = ""
}

/** 연결이 잡힌 뒤 소켓에 쓰기 직전의 요청을 본다(OkHttp 가 더한 Host·Connection·Accept-Encoding 포함). */
internal object CaptureSent : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        request.tag(SentRequest::class.java)?.let { sent ->
            sent.headers = FileFetcher.redactedHeaders(request)
            sent.bytes = FileFetcher.requestBytes(request)
            sent.requestLine = FileFetcher.requestLine(request)
        }
        return chain.proceed(request)
    }
}
