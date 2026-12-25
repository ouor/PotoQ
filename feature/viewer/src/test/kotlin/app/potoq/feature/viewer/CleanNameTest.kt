package app.potoq.feature.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 2B-11: 보낸 앱이 준 파일 이름은 화면에 보이기 전에 다듬는다. */
class CleanNameTest {
    @Test fun keepsNormalName() = assertEquals("IMG_20261225_151203.jpg", cleanName("IMG_20261225_151203.jpg"))

    @Test fun dropsControlCharsAndTrims() = assertEquals("a b.jpg", cleanName("  a\u0000 b\n.jpg\t "))

    @Test fun capsLength() = assertEquals(255, cleanName("x".repeat(1_000))!!.length)

    @Test fun blankIsNull() {
        assertNull(cleanName(null))
        assertNull(cleanName("   "))
        assertNull(cleanName("\u0001\u0002"))
    }
}
