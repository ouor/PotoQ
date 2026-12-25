package app.potoq.core.media.decode

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 외부 스트림이 [BoundedRead.read] 의 시간 안에 끝나지 않았다. */
class ReadTimeoutException(ms: Long) : IOException("no end of stream within ${ms}ms")

/** 외부 스트림이 [BoundedRead.read] 의 크기 한도를 넘었다. */
class ReadTooLargeException(max: Long) : IOException("stream larger than $max bytes")

/**
 * 끝나지 않을 수 있는 외부 provider 스트림을 시간·크기 한도 안에서 메모리로 읽는다(디코딩 풀을 막지 않게).
 * 막힌 read 는 코루틴 취소로 풀리지 않으므로, 시간이 지나거나 호출자가 취소하면 감시 코루틴이 스트림을 닫아 read 를 깨운다.
 */
object BoundedRead {
    suspend fun read(timeoutMs: Long, maxBytes: Long, open: () -> InputStream): ByteArray = coroutineScope {
        val stream = AtomicReference<InputStream?>()
        val done = AtomicBoolean(false)
        val timedOut = AtomicBoolean(false)
        fun closeNow() = runCatching { stream.get()?.close() }
        val watchdog = launch {
            try {
                delay(timeoutMs)
                timedOut.set(true)
            } finally {
                if (!done.get()) closeNow()
            }
        }
        try {
            withContext(Dispatchers.IO) {
                val input = open()
                stream.set(input)
                if (timedOut.get()) closeNow()
                input.use { copy(it, maxBytes) }
            }
        } catch (e: IOException) {
            throw if (timedOut.get()) ReadTimeoutException(timeoutMs) else e
        } finally {
            done.set(true)
            watchdog.cancel()
        }
    }

    private fun copy(input: InputStream, maxBytes: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) throw ReadTooLargeException(maxBytes)
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
