package app.potoq.buildlogic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 모듈 규칙 판정(ARCHITECTURE 3.1, ADR-0007). 정규식·경로 비교가 틀어져 검사가 조용히 꺼지지 않게 고정한다. */
class ModuleRulesTest {
    @Test
    fun featureMayNotReachDatabase() {
        val v = ModuleRules.projectViolations(":feature:photos", listOf(":core:domain", ":core:database"))
        assertEquals(1, v.size)
        assertTrue(v.single().contains(":core:database"))
    }

    @Test
    fun analysisMayNotReachDownloadOrSettings() {
        val v = ModuleRules.projectViolations(":core:analysis", listOf(":core:ml", ":core:download", ":core:settings"))
        assertEquals(2, v.size)
    }

    @Test
    fun dataMayUseEveryCore() {
        val all = listOf(":core:domain", ":core:database", ":core:media", ":core:index", ":core:ml", ":core:analysis", ":core:download", ":core:settings")
        assertEquals(emptyList<String>(), ModuleRules.projectViolations(":core:data", all))
    }

    @Test
    fun unknownModuleIsRejected() {
        assertEquals(1, ModuleRules.projectViolations(":core:newthing", emptyList()).size)
    }

    @Test
    fun networkLibrariesOutsideDownloadFail() {
        val reached = mapOf(
            "com.squareup.okhttp3:okhttp" to ":core:media > okhttp",
            "com.google.firebase:firebase-analytics" to ":core:media > firebase",
            "com.squareup.okio:okio" to ":core:media > okio",
            "io.coil-kt.coil3:coil-network-okhttp" to ":core:media > coil-network",
        )
        val v = ModuleRules.libraryViolations(":core:media", reached, "releaseRuntimeClasspath")
        assertEquals(3, v.size)
        assertTrue(v.none { it.contains("okio") })
    }

    @Test
    fun downloadMayUseOkHttpButNotOtherNetworkLibraries() {
        val reached = mapOf(
            "com.squareup.okhttp3:okhttp" to ":core:download > okhttp",
            "com.squareup.okhttp3:logging-interceptor" to ":core:download > logging",
            "com.microsoft.onnxruntime:onnxruntime-android-qnn" to ":core:download > ort",
        )
        val v = ModuleRules.libraryViolations(":core:download", reached, "releaseRuntimeClasspath")
        assertEquals(2, v.size)
        assertTrue(v.none { it.contains("okhttp3:okhttp ") })
    }

    @Test
    fun onnxRuntimeAarIsBannedEverywhere() {
        val v = ModuleRules.libraryViolations(":core:ml", mapOf("com.microsoft.onnxruntime:onnxruntime-android-qnn" to "x"), "c")
        assertEquals(1, v.size)
    }
}
