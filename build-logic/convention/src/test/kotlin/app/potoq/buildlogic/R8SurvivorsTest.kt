package app.potoq.buildlogic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** M4: R8 뒤 남은 클래스 판정(mapping.txt). 남은 코드가 조금이라도 있으면 그 클래스는 "남음". */
class R8SurvivorsTest {
    private val mapping = """
        # compiler: R8
        app.potoq.core.ui.status.StatusBannerKind${'$'}Companion -> a.b:
        # {"id":"sourceFile","fileName":"StatusBanner.kt"}
            int x -> a
            java.lang.String com.example.Moved.label -> b
            1:3:void open(java.lang.String):10:12 -> c
            4:9:void okhttp3.internal.Inlined.connect(java.net.Socket):20:25 -> c
            10:12:java.lang.String bar():30:32 -> d
              # {"id":"com.android.tools.r8.synthesized"}
        okhttp3.OkHttpClient -> c.d:
    """.trimIndent().lineSequence()

    @Test
    fun keptMergedAndInlinedClassesSurvive() {
        val s = survivingClasses(mapping)
        assertTrue("app/potoq/core/ui/status/StatusBannerKind\$Companion" in s)
        assertTrue("okhttp3/OkHttpClient" in s)
        assertTrue("inlined origin", "okhttp3/internal/Inlined" in s)
        assertTrue("moved field origin", "com/example/Moved" in s)
        assertFalse("parameter type is not an origin", "java/net/Socket" in s)
        assertFalse("return type is not an origin", "java/lang/String" in s)
    }

    @Test
    fun removedClassIsNotASurvivor() {
        assertFalse("androidx/media3/datasource/DefaultHttpDataSource" in survivingClasses(mapping))
    }

    @Test
    fun outsideAllowlistOnlyFailsIfItSurvives() {
        val hits = mapOf(
            "androidx/media3/datasource/DefaultHttpDataSource" to setOf("java.net.HttpURLConnection"),
            "okhttp3/internal/Inlined" to setOf("java.net.Socket"),
            "okhttp3/OkHttpClient" to setOf("javax.net.SocketFactory"),
        )
        val outside = networkViolations(hits, listOf("okhttp3/OkHttpClient"))
        val survivors = survivingClasses(mapping)
        assertEquals(setOf("okhttp3/internal/Inlined"), outside.filterKeys { it in survivors }.keys)
    }
}
