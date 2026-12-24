import app.potoq.buildlogic.PotoqSdk
import app.potoq.buildlogic.QnnPackaging
import app.potoq.buildlogic.configureAndroidCompose
import app.potoq.buildlogic.configureKotlinAndroid
import app.potoq.buildlogic.configureTestDependencies
import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.apply
import org.gradle.kotlin.dsl.configure

/** `:app` 전용. Compose, Lint, 모듈 규칙, 네트워크 격리 검사, Dependency Guard, QNN so 포장을 한 번에 건다. */
class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            apply(plugin = "com.android.application")
            apply(plugin = "org.jetbrains.kotlin.plugin.compose")
            apply(plugin = "potoq.lint")
            apply(plugin = "potoq.module.rules")
            apply(plugin = "potoq.network.isolation")
            apply(plugin = "com.dropbox.dependency-guard")

            extensions.configure<ApplicationExtension> {
                configureKotlinAndroid(this)
                configureAndroidCompose(this)
                defaultConfig.targetSdk = PotoqSdk.TARGET
                defaultConfig.ndk.abiFilters += PotoqSdk.ABI
                defaultConfig.testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
                lint.checkDependencies = true
                QnnPackaging.configure(this)
            }
            configureTestDependencies()
        }
    }
}
