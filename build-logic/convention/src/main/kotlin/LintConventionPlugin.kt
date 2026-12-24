import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.dsl.Lint
import com.android.build.api.dsl.TestExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.apply
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

/** Lint 공통 설정 + 우리 규칙(`:lint`, 예: PotoqNetworkOutsideDownload). 오류면 lint 작업 실패. */
class LintConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            when {
                pluginManager.hasPlugin("com.android.application") -> configure<ApplicationExtension> { lint(Lint::potoq) }
                pluginManager.hasPlugin("com.android.library") -> configure<LibraryExtension> { lint(Lint::potoq) }
                pluginManager.hasPlugin("com.android.test") -> configure<TestExtension> { lint(Lint::potoq) }
                else -> {
                    apply(plugin = "com.android.lint")
                    configure<Lint>(Lint::potoq)
                }
            }
            dependencies { "lintChecks"(project(":lint")) }
        }
    }
}

private fun Lint.potoq() {
    abortOnError = true
    xmlReport = true
    sarifReport = true
    disable += "GradleDependency"
    disable += "AndroidGradlePluginVersion"
    disable += "NewerVersionAvailable"
    error += "PotoqNetworkOutsideDownload"
}
