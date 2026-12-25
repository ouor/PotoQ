package app.potoq.core.common.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagArgsTest {
    @Test
    fun quotedWordsStayTogether() {
        assertEquals(listOf("search", "고양이 사진", "--k", "20"), DiagArgs.split("""search "고양이 사진" --k 20"""))
        assertEquals(listOf("a b", "c"), DiagArgs.split("  'a b'   c "))
    }

    @Test
    fun escapesInsideDoubleQuotes() {
        assertEquals(listOf("""say "hi" \ ok"""), DiagArgs.split(""""say \"hi\" \\ ok""""))
        assertEquals(listOf("", "x"), DiagArgs.split("""'' x"""))
    }

    @Test(expected = IllegalArgumentException::class)
    fun unclosedQuoteFails() {
        DiagArgs.split("""search "cat""")
    }

    @Test
    fun optionsFlagsAndPositionals() {
        val args = listOf("reindex", "50", "--stage", "ocr", "--dry")
        assertEquals("ocr", DiagArgs.option(args, "stage"))
        assertNull(DiagArgs.option(args, "k"))
        assertTrue(DiagArgs.flag(args, "dry"))
        assertFalse(DiagArgs.flag(args, "full"))
        assertEquals(listOf("reindex", "50"), DiagArgs.positional(args, valued = setOf("stage")))
    }
}
