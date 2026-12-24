package app.potoq.buildlogic

import com.android.build.api.dsl.CommonExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.kotlin.dsl.assign
import org.gradle.kotlin.dsl.configure
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

/**
 * ARCHITECTURE 3.3: compileSdk 37, minSdk 34, Java 21. targetSdk는 앱·테스트 플러그인에서 36.
 * compileSdk 는 37.1(부 API 레벨): Compose BOM 2026.12(animation 1.13 등)이 37.1 이상을 요구한다.
 */
internal object PotoqSdk {
    const val COMPILE = 37
    const val COMPILE_MINOR = 1
    const val MIN = 34
    const val TARGET = 36
    const val JAVA = 21
    const val ABI = "arm64-v8a"
}

internal fun Project.configureKotlinAndroid(common: CommonExtension) {
    common.apply {
        compileSdk {
            version = release(PotoqSdk.COMPILE) { minorApiLevel = PotoqSdk.COMPILE_MINOR }
        }
        defaultConfig.apply {
            minSdk = PotoqSdk.MIN
        }
        compileOptions.apply {
            sourceCompatibility = JavaVersion.VERSION_21
            targetCompatibility = JavaVersion.VERSION_21
        }
    }
    extensions.configure<KotlinAndroidProjectExtension> {
        jvmToolchain(PotoqSdk.JAVA)
        compilerOptions {
            jvmTarget = JvmTarget.JVM_21
            commonCompilerOptions()
        }
    }
}

internal fun Project.configureKotlinJvm() {
    extensions.configure<JavaPluginExtension> {
        toolchain.languageVersion = JavaLanguageVersion.of(PotoqSdk.JAVA)
    }
    extensions.configure<KotlinJvmProjectExtension> {
        jvmToolchain(PotoqSdk.JAVA)
        compilerOptions {
            jvmTarget = JvmTarget.JVM_21
            commonCompilerOptions()
        }
    }
}

private fun org.jetbrains.kotlin.gradle.dsl.KotlinJvmCompilerOptions.commonCompilerOptions() {
    freeCompilerArgs.add("-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi")
}
