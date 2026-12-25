package app.potoq.core.common.log

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class PotoqLogTest {
    private val seen = mutableListOf<String>()

    @After
    fun reset() {
        PotoqLog.sink = PotoqLog.Sink { _, _, _, _ -> }
        PotoqLog.level = PotoqLog.Priority.DEBUG
    }

    @Test
    fun belowLevelDoesNotBuildTheMessage() {
        var built = 0
        PotoqLog.sink = PotoqLog.Sink { p, tag, m, _ -> seen += "$p $tag $m" }
        PotoqLog.level = PotoqLog.Priority.WARN
        PotoqLog.d("T") { built++; "d" }
        PotoqLog.i("T") { built++; "i" }
        PotoqLog.w("T") { built++; "w" }
        PotoqLog.e("T") { built++; "e" }
        assertEquals(2, built)
        assertEquals(listOf("WARN T w", "ERROR T e"), seen)
    }

    @Test
    fun offSilencesEverything() {
        var built = 0
        PotoqLog.sink = PotoqLog.Sink { _, _, m, _ -> seen += m }
        PotoqLog.level = PotoqLog.Priority.OFF
        PotoqLog.e("T") { built++; "e" }
        assertEquals(0, built)
        assertEquals(emptyList<String>(), seen)
    }
}
