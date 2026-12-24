package app.potoq.core.download

import kotlinx.coroutines.flow.Flow

/** 네트워크 사용 기록(X-09) 조회. 쓰는 곳은 이 모듈의 받기 코드뿐이다. */
interface NetworkLog {
    /** 최근순. */
    fun entries(): Flow<List<NetworkLogRecord>>

    /** 보낸 바이트 합(요청 헤더 크기). */
    fun totalBytesSent(): Flow<Long>
}

/**
 * 요청 한 번. [path] 는 쿼리를 뺀 경로(서명된 임시 주소의 토큰을 남기지 않는다).
 * [result] 는 COMPLETED, FAILED, CANCELLED, RESUMED(206 이어받기) 중 하나.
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
) {
    companion object {
        const val PURPOSE_MODEL_DOWNLOAD = "MODEL_DOWNLOAD"
        const val COMPLETED = "COMPLETED"
        const val FAILED = "FAILED"
        const val CANCELLED = "CANCELLED"
        const val RESUMED = "RESUMED"
    }
}
