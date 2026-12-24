import app.potoq.buildlogic.configureKotlinJvm
import app.potoq.buildlogic.configureTestDependencies
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.apply

/** 순수 Kotlin(JVM) 모듈: `:core:model`, `:core:domain`, `:core:common`, `:core:testing`. Android 타입 금지(규칙 2). */
class JvmLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            apply(plugin = "org.jetbrains.kotlin.jvm")
            apply(plugin = "potoq.lint")
            apply(plugin = "potoq.module.rules")
            configureKotlinJvm()
            configureTestDependencies()
        }
    }
}
