import app.potoq.buildlogic.lib
import app.potoq.buildlogic.libs
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.apply
import org.gradle.kotlin.dsl.dependencies

/**
 * `:feature:*` 공통. 규칙 1에 따라 feature가 쓸 수 있는 core 모듈만 미리 넣는다.
 * 화면은 Hilt 멀티바인딩 `EntryProviderInstaller` 로 등록한다(ADR-0011).
 */
class AndroidFeatureConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            apply(plugin = "potoq.android.library.compose")
            apply(plugin = "potoq.hilt")

            dependencies {
                "implementation"(project(":core:ui"))
                "implementation"(project(":core:designsystem"))
                "implementation"(project(":core:domain"))
                "implementation"(project(":core:model"))
                "implementation"(project(":core:navigation"))
                "implementation"(project(":core:common"))

                "implementation"(libs.lib("androidx-compose-material3"))
                "implementation"(libs.lib("androidx-lifecycle-runtime-compose"))
                "implementation"(libs.lib("androidx-lifecycle-viewmodel-compose"))
                "implementation"(libs.lib("androidx-hilt-lifecycle-viewmodel-compose"))

                "testImplementation"(project(":core:testing"))
            }
        }
    }
}
