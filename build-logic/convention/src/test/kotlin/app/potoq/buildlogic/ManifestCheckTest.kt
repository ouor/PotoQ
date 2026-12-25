package app.potoq.buildlogic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 병합 매니페스트 판정(ARCHITECTURE 6장, r4): 권한·구성요소 허용 목록, 백업, cdsprpc, 릴리스 평문 금지. */
class ManifestCheckTest {
    @get:Rule val tmp = TemporaryFolder()

    private val perms = setOf("android.permission.READ_MEDIA_IMAGES")
    private val components = listOf("activity app.potoq.MainActivity", "debug: activity app.potoq.debug.DebugMenuActivity")

    private fun manifest(extraApp: String = "", perm: String = "android.permission.READ_MEDIA_IMAGES", body: String = "", native: Boolean = true) =
        tmp.newFile().apply {
            writeText(
                """<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="app.potoq">
                  <uses-permission android:name="$perm"/>
                  <application android:allowBackup="false" $extraApp>
                    ${if (native) "<uses-native-library android:name=\"libcdsprpc.so\" android:required=\"false\"/>" else ""}
                    <activity android:name="app.potoq.MainActivity"/>
                    $body
                  </application>
                </manifest>""",
            )
        }

    @Test
    fun cleanManifestPasses() {
        val r = checkManifest(manifest(), perms, components, release = true)
        assertEquals(emptyList<String>(), r.problems)
        assertEquals(setOf("activity app.potoq.MainActivity"), r.components)
    }

    @Test
    fun extraPermissionFails() {
        val r = checkManifest(manifest(perm = "android.permission.INTERNET"), perms, components, release = false)
        assertTrue(r.problems.single().contains("android.permission.INTERNET"))
    }

    @Test
    fun debugComponentOnlyAllowedInDebug() {
        val m = manifest(body = "<activity android:name=\"app.potoq.debug.DebugMenuActivity\"/>")
        assertEquals(emptyList<String>(), checkManifest(m, perms, components, release = false).problems)
        assertEquals(1, checkManifest(m, perms, components, release = true).problems.size)
    }

    @Test
    fun unknownProviderFails() {
        val m = manifest(body = "<provider android:name=\"ai.onnxruntime.TelemetryInitializer\" android:authorities=\"x\"/>")
        assertTrue(checkManifest(m, perms, components, release = false).problems.single().contains("TelemetryInitializer"))
    }

    @Test
    fun releaseRejectsCleartextAndNetworkSecurityConfig() {
        val m = manifest(extraApp = "android:usesCleartextTraffic=\"true\" android:networkSecurityConfig=\"@xml/n\"")
        assertEquals(2, checkManifest(m, perms, components, release = true).problems.size)
        assertEquals(emptyList<String>(), checkManifest(m, perms, components, release = false).problems)
    }

    @Test
    fun missingCdsprpcAndBackupFail() {
        val m = tmp.newFile().apply {
            writeText("""<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application/></manifest>""")
        }
        assertEquals(2, checkManifest(m, perms, components, release = false).problems.size)
    }
}
