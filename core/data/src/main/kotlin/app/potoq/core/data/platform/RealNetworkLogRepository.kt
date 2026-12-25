package app.potoq.core.data.platform

import app.potoq.core.domain.NetworkLogRepository
import app.potoq.core.download.NetworkLog
import app.potoq.core.download.NetworkLogRecord
import app.potoq.core.model.NetworkLogEntry
import app.potoq.core.model.NetworkPurpose
import app.potoq.core.model.NetworkResult
import app.potoq.core.model.SentHeader
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/** 도메인 [NetworkLogRepository] ← `:core:download` [NetworkLog](download.db `network_log`). */
internal class RealNetworkLogRepository @Inject constructor(private val log: NetworkLog) : NetworkLogRepository {
    override fun entries(): Flow<List<NetworkLogEntry>> = log.entries().map { rows -> rows.map { it.toDomain() } }

    override fun totalBytesSent(): Flow<Long> = log.totalBytesSent()
}

private fun NetworkLogRecord.toDomain() = NetworkLogEntry(
    id = id,
    timestamp = timestamp,
    purpose = NetworkPurpose.MODEL_DOWNLOAD,
    host = host,
    path = path,
    bytesReceived = bytesReceived,
    bytesSent = bytesSent,
    httpStatus = httpStatus,
    result = runCatching { NetworkResult.valueOf(result) }.getOrDefault(NetworkResult.FAILED),
    durationMs = durationMs,
    requestHeaders = requestHeaders.map { (name, value) -> SentHeader(name, value) },
    url = url.ifEmpty { "https://$host$path" },
    requestLine = requestLine.ifEmpty { null },
)
