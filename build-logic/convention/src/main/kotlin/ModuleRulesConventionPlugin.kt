import app.potoq.buildlogic.CheckModuleRulesTask
import app.potoq.buildlogic.capitalized
import com.android.build.api.variant.AndroidComponentsExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.register

/**
 * 모듈마다 자기 의존만 검사하는 `checkModuleRules` (ARCHITECTURE 3.2 r2).
 * Android: 변형마다 compile/runtime classpath 를 검사하고 `pre<Variant>Build` 에 걸어 빌드가 실패하게 한다.
 * JVM: compileClasspath/runtimeClasspath 를 검사하고 `compileKotlin` 에 건다.
 * 전체 검사: `./gradlew checkModuleRules` (모든 모듈의 같은 이름 작업이 실행된다).
 */
class ModuleRulesConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            val aggregate = tasks.register("checkModuleRules") {
                group = "verification"
                description = "이 모듈의 의존 규칙과 네트워크 라이브러리 금지 규칙을 검사한다."
            }
            tasks.matching { it.name == "check" }.configureEach { dependsOn(aggregate) }

            val projectPath = path
            fun register(configuration: Configuration): TaskProvider<CheckModuleRulesTask> {
                val task = tasks.register<CheckModuleRulesTask>("checkModuleRules${configuration.name.capitalized()}") {
                    group = "verification"
                    modulePath.set(projectPath)
                    configurationName.set(configuration.name)
                    rootComponent.set(configuration.incoming.resolutionResult.rootComponent)
                    report.set(layout.buildDirectory.file("reports/module-rules/${configuration.name}.txt"))
                }
                aggregate.configure { dependsOn(task) }
                return task
            }

            pluginManager.withPlugin("com.android.base") {
                extensions.getByType(AndroidComponentsExtension::class.java).onVariants { variant ->
                    val checks = listOf(register(variant.compileConfiguration), register(variant.runtimeConfiguration))
                    val preBuild = "pre${variant.name.capitalized()}Build"
                    tasks.matching { it.name == preBuild }.configureEach { dependsOn(checks) }
                }
            }
            pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
                val checks = listOf("compileClasspath", "runtimeClasspath").map { register(configurations.getByName(it)) }
                tasks.matching { it.name == "compileKotlin" }.configureEach { dependsOn(checks) }
            }
        }
    }
}
