import app.potoq.buildlogic.PotoqSdk
import app.potoq.buildlogic.configureKotlinAndroid
import app.potoq.buildlogic.configureTestDependencies
import app.potoq.buildlogic.potoqNamespace
import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.apply
import org.gradle.kotlin.dsl.configure

/** Android 라이브러리 모듈 공통. 네임스페이스는 경로에서 만든다(`:core:media` → `app.potoq.core.media`). */
class AndroidLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            apply(plugin = "com.android.library")
            apply(plugin = "potoq.lint")
            apply(plugin = "potoq.module.rules")

            extensions.configure<LibraryExtension> {
                configureKotlinAndroid(this)
                namespace = potoqNamespace
                defaultConfig.testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
                testOptions.targetSdk = PotoqSdk.TARGET
                lint.targetSdk = PotoqSdk.TARGET
            }
            configureTestDependencies()
        }
    }
}
