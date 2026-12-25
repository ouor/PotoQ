package app.potoq.core.download

import kotlinx.coroutines.flow.Flow

/** 네트워크 사용 기록(X-09) 조회. 쓰는 곳은 이 모듈의 받기 코드뿐이다. */
interface NetworkLog {
    /** 최근순. */
    fun entries(): Flow<List<NetworkLogRecord>>

    /** 보낸 바이트 합(요청 줄 + 헤더, [NetworkLogRecord.bytesSent] 의 합). */
    fun totalBytesSent(): Flow<Long>
}

/**
 * 요청 한 번. [path] 는 쿼리를 뺀 경로(서명된 임시 주소의 토큰을 남기지 않는다).
 * [result] 는 COMPLETED, FAILED, CANCELLED, RESUMED(206 이어받기) 중 하나.
 * [bytesSent]·[requestHeaders] 는 네트워크 인터셉터가 잡은 최종 요청(OkHttp 가 더한 Host·Connection 포함)이다.
 * 자격 증명 헤더 값은 [HIDDEN] 으로 바꿔 저장한다(지금은 없다). 보내기 전에 끊기면 0 바이트, 빈 목록, 빈 [requestLine].
 * [bytesSent] 는 HTTP 수준(요청 줄 + 헤더, HTTP/1.1 만 쓰므로 실제로 쓴 글자). TLS·TCP 바이트는 들어가지 않는다.
 * [url] 은 `https://호스트/경로`, [requestLine] 은 `GET /경로 HTTP/1.1`. 쿼리는 둘 다 [HIDDEN] 으로 가리지만 [bytesSent] 에는 실제 길이로 들어간다.
 */
data class NetworkLogRecord(
    val id: Long,
    val timestamp: Long,
    val purpose: String,
    val host: String,
    val path: String,
    val bytesReceived: Long,
    val bytesSent: Long,
    val httpStatus: Int?,
    val result: String,
    val durationMs: Long,
    val requestHeaders: List<Pair<String, String>> = emptyList(),
    val url: String = "",
    val requestLine: String = "",
) {
    companion object {
        const val HIDDEN = "(hidden)"
        const val PURPOSE_MODEL_DOWNLOAD = "MODEL_DOWNLOAD"
        const val COMPLETED = "COMPLETED"
        const val FAILED = "FAILED"
        const val CANCELLED = "CANCELLED"
        const val RESUMED = "RESUMED"
    }
}
