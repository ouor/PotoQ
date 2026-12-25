package app.potoq.core.download.run

import app.potoq.core.download.NetworkLog
import app.potoq.core.download.NetworkLogRecord
import app.potoq.core.download.db.NetworkLogDao
import app.potoq.core.download.db.SentHeaderCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

internal class NetworkLogImpl @Inject constructor(private val dao: NetworkLogDao) : NetworkLog {
    override fun entries(): Flow<List<NetworkLogRecord>> = dao.observe().map { rows ->
        rows.map {
            NetworkLogRecord(
                it.id, it.ts, it.purpose, it.host, it.path, it.bytesReceived, it.bytesSent, it.httpStatus, it.result, it.durationMs,
                SentHeaderCodec.decode(it.requestHeaders),
                url = it.url.ifEmpty { "https://${it.host}${it.path}" },
                requestLine = it.requestLine,
            )
        }
    }

    override fun totalBytesSent(): Flow<Long> = dao.observeBytesSent()
}
