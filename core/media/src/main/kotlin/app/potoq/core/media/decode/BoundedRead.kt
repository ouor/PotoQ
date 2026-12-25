package app.potoq.core.media.decode

import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 외부 스트림이 [BoundedRead.read] 의 시간 안에 끝나지 않았다(열기 포함). */
class ReadTimeoutException(ms: Long) : IOException("no end of stream within ${ms}ms")

/** 외부 스트림이 [BoundedRead.read] 의 크기 한도를 넘었다. */
class ReadTooLargeException(max: Long) : IOException("stream larger than $max bytes")

/**
 * 끝나지 않을 수 있는 외부 provider 스트림을 시간·크기 한도 안에서 메모리로 읽는다(디코딩 풀을 막지 않게).
 * **열기와 읽기 모두** 한도 안이다(보안 리뷰 c2 #2). 막힌 열기·읽기는 코루틴 취소로 풀리지 않으므로 호출자와 묶이지 않은
 * IO 작업에서 돌리고, 시간이 지나거나 호출자가 취소하면 [Cancel] 에 걸린 동작(CancellationSignal 등)과 스트림 닫기로 깨운 뒤
 * 기다리지 않고 돌아온다. 결과는 읽은 버퍼를 복사 없이 감싼 [ByteBuffer](크기를 알면 미리 잡아 힙 ≈ 파일 크기).
 */
object BoundedRead {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 열기·읽기를 깨우는 동작을 거는 곳. 시간이 지나거나 취소되면 한 번 부른다. */
    class Cancel internal constructor() {
        private val hooks = CopyOnWriteArrayList<() -> Unit>()
        private val fired = AtomicBoolean(false)

        fun onCancel(block: () -> Unit) {
            hooks += block
            if (fired.get()) runCatching(block)
        }

        internal fun fire() {
            if (fired.compareAndSet(false, true)) hooks.forEach { runCatching(it) }
        }
    }

    /** [open] 은 스트림과, 알면 그 크기(바이트)를 돌려준다. */
    suspend fun read(timeoutMs: Long, maxBytes: Long, open: (Cancel) -> Pair<InputStream, Long?>): ByteBuffer {
        val cancel = Cancel()
        val stream = AtomicReference<InputStream?>()
        cancel.onCancel { stream.get()?.close() }
        val result = CompletableDeferred<ByteBuffer>()
        scope.launch {
            try {
                val (input, size) = open(cancel)
                stream.set(input)
                if (result.isCompleted) runCatching { input.close() }
                input.use { result.complete(copy(it, size, maxBytes)) }
            } catch (e: Throwable) {
                result.completeExceptionally(e)
            }
        }
        var ok = false
        try {
            val r = withTimeoutOrNull(timeoutMs) { result.await() } ?: throw ReadTimeoutException(timeoutMs)
            ok = true
            return r
        } finally {
            if (!ok) {
                result.cancel()
                cancel.fire()
            }
        }
    }

    private fun copy(input: InputStream, size: Long?, maxBytes: Long): ByteBuffer {
        if (size != null && size > maxBytes) throw ReadTooLargeException(maxBytes)
        val limit = maxBytes.coerceAtMost(Int.MAX_VALUE - 16L).toInt()
        // 크기를 알면 그만큼(+1: 끝 확인), 모르면 64 KB 부터 두 배씩.
        var buf = ByteArray(((size ?: INITIAL) + 1).coerceIn(1L, limit + 1L).toInt())
        var count = 0
        while (true) {
            if (count == buf.size) {
                if (count > limit) throw ReadTooLargeException(maxBytes)
                buf = buf.copyOf(minOf(limit + 1L, buf.size * 2L).toInt())
            }
            val n = input.read(buf, count, buf.size - count)
            if (n < 0) break
            count += n
            if (count > limit) throw ReadTooLargeException(maxBytes)
        }
        return ByteBuffer.wrap(buf, 0, count).slice()
    }

    private const val INITIAL = 64L * 1024
}
