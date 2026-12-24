package app.potoq.core.ml

import android.content.pm.PackageManager
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** ADR-0001 r4: ORT AAR 의 Java 부분(1DS 텔레메트리)이 들어오지 않았는지. */
class NoOrtJavaTest {
    private val context = TestBundle.context

    @Test fun noOrtProvider() {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PROVIDERS)
        val providers = info.providers.orEmpty().map { it.name }
        assertThat(providers.filter { it.startsWith("ai.onnxruntime") }).isEmpty()
    }

    @Test fun noOrtJavaClasses() {
        val found = runCatching { Class.forName("ai.onnxruntime.OrtEnvironment") }.isSuccess
        assertThat(found).isFalse()
    }

    @Test fun noInternetPermission() {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        assertThat(info.requestedPermissions.orEmpty().toList()).doesNotContain("android.permission.INTERNET")
    }
}
