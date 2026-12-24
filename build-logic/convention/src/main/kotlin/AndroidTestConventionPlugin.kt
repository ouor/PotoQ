import app.potoq.buildlogic.PotoqSdk
import app.potoq.buildlogic.configureKotlinAndroid
import app.potoq.buildlogic.potoqNamespace
import com.android.build.api.dsl.TestExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.apply
import org.gradle.kotlin.dsl.configure

/** `:benchmark` (com.android.test). */
class AndroidTestConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            apply(plugin = "com.android.test")
            apply(plugin = "potoq.module.rules")
            extensions.configure<TestExtension> {
                configureKotlinAndroid(this)
                namespace = potoqNamespace
                defaultConfig.targetSdk = PotoqSdk.TARGET
                defaultConfig.testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
            }
        }
    }
}
