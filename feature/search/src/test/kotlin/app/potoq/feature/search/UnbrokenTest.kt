package app.potoq.feature.search

import org.junit.Assert.assertEquals
import org.junit.Test

/** QA B-m26: 분석 비율 줄은 "/" 뒤에서만 줄바꿈하고 숫자 안에서는 끊지 않는다. */
class UnbrokenTest {
    private val wj = '\u2060'
    private val zw = '\u200B'

    @Test
    fun breaksOnlyAfterSlash() {
        val out = "1,164/${zw}1,879장에서".unbroken()
        val parts = out.split(zw)
        assertEquals(2, parts.size)
        // 보이는 글자는 그대로다.
        assertEquals("1,164/", parts[0].replace(wj.toString(), ""))
        assertEquals("1,879장에서", parts[1].replace(wj.toString(), ""))
        // 각 부분의 글자 사이마다 결합자가 있다.
        assertEquals("1${wj},${wj}1${wj}6${wj}4${wj}/", parts[0])
    }

    @Test
    fun noBreakPointMeansOneUnit() {
        assertEquals("1${wj}2", "12".unbroken())
        assertEquals("", "".unbroken())
    }
}
