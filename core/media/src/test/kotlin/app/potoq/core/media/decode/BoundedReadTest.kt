package app.potoq.core.media.decode

import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Test

class BoundedReadTest {
    @Test fun readsWholeStream() = runBlocking {
        val bytes = BoundedRead.read(1_000, 100) { ByteArrayInputStream(ByteArray(10) { it.toByte() }) to null }
        assertThat(bytes.remaining()).isEqualTo(10)
    }

    @Test fun neverEndingStreamTimesOutAndFreesTheThread() {
        // provider 파이프처럼: 끝없이 막히고, 다른 스레드가 close 하면 read 가 IOException 으로 깨어난다.
        val closed = CountDownLatch(1)
        val source = object : InputStream() {
            override fun read(): Int {
                if (!closed.await(30, TimeUnit.SECONDS)) error("never closed")
                throw IOException("closed")
            }
            override fun close() = closed.countDown()
        }
        val start = System.nanoTime()
        assertThrows(ReadTimeoutException::class.java) { runBlocking { BoundedRead.read(200, 100) { source to null } } }
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(2_000)
    }

    @Test fun tooLargeFails() {
        assertThrows(ReadTooLargeException::class.java) { runBlocking { BoundedRead.read(1_000, 5) { ByteArrayInputStream(ByteArray(10)) to null } } }
    }

    @Test fun hangingOpenTimesOutAndFiresCancel() {
        val woke = CountDownLatch(1)
        val start = System.nanoTime()
        assertThrows(ReadTimeoutException::class.java) {
            runBlocking {
                BoundedRead.read(200, 100) { cancel ->
                    cancel.onCancel { woke.countDown() }
                    woke.await(30, TimeUnit.SECONDS) // provider 가 열기에서 멈춘 것처럼
                    throw IOException("cancelled")
                }
            }
        }
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(2_000)
        assertThat(woke.count).isEqualTo(0)
    }

    @Test fun knownSizeReadsExactly() = runBlocking {
        val b = BoundedRead.read(1_000, 100) { ByteArrayInputStream(ByteArray(50) { 7 }) to 50L }
        assertThat(b.remaining()).isEqualTo(50)
        assertThat(b.get(49)).isEqualTo(7.toByte())
    }
}
