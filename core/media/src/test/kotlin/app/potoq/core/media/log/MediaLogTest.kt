package app.potoq.core.media.log

import app.potoq.core.common.log.PotoqLog
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test

class MediaLogTest {
    private val lines = mutableListOf<String>()
    private val old = PotoqLog.sink

    init {
        MediaLog.resetForTest()
        PotoqLog.sink = PotoqLog.Sink { _, tag, message, _ -> lines += "$tag $message" }
    }

    @After fun tearDown() { PotoqLog.sink = old }

    @Test fun sameErrorOncePerMinuteWithSuppressedCount() {
        repeat(5) { MediaLog.eThrottled(MediaLog.MEDIA, "k", nowMs = 1_000L + it) { "boom" } }
        MediaLog.eThrottled(MediaLog.MEDIA, "other", nowMs = 1_500L) { "other" }
        MediaLog.eThrottled(MediaLog.MEDIA, "k", nowMs = 61_001L) { "boom" }
        assertThat(lines).containsExactly(
            "Potoq/Media boom",
            "Potoq/Media other",
            "Potoq/Media boom (+4 same in last minute)",
        ).inOrder()
    }
}
