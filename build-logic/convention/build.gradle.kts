import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `kotlin-dsl`
}

group = "app.potoq.buildlogic"

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_21
    }
}

dependencies {
    compileOnly(libs.android.gradlePlugin)
    compileOnly(libs.android.tools.common)
    compileOnly(libs.compose.gradlePlugin)
    compileOnly(libs.kotlin.gradlePlugin)
    compileOnly(libs.ksp.gradlePlugin)
    // 릴리스 클래스 바이트코드 검사(verifyNetworkIsolation)에 쓴다.
    implementation(libs.asm)
    // 보안 빌드 검사(모듈 규칙·네트워크 격리·매니페스트) 판정 테스트(아키텍처 리뷰 m4).
    testImplementation(libs.junit)
}

tasks {
    validatePlugins {
        enableStricterValidation = true
        failOnWarning = true
    }
}

gradlePlugin {
    plugins {
        register("androidApplication") {
            id = libs.plugins.potoq.android.application.get().pluginId
            implementationClass = "AndroidApplicationConventionPlugin"
        }
        register("androidLibrary") {
            id = libs.plugins.potoq.android.library.asProvider().get().pluginId
            implementationClass = "AndroidLibraryConventionPlugin"
        }
        register("androidLibraryCompose") {
            id = libs.plugins.potoq.android.library.compose.get().pluginId
            implementationClass = "AndroidLibraryComposeConventionPlugin"
        }
        register("androidFeature") {
            id = libs.plugins.potoq.android.feature.get().pluginId
            implementationClass = "AndroidFeatureConventionPlugin"
        }
        register("androidTest") {
            id = libs.plugins.potoq.android.test.get().pluginId
            implementationClass = "AndroidTestConventionPlugin"
        }
        register("jvmLibrary") {
            id = libs.plugins.potoq.jvm.library.get().pluginId
            implementationClass = "JvmLibraryConventionPlugin"
        }
        register("hilt") {
            id = libs.plugins.potoq.hilt.get().pluginId
            implementationClass = "HiltConventionPlugin"
        }
        register("lint") {
            id = libs.plugins.potoq.lint.get().pluginId
            implementationClass = "LintConventionPlugin"
        }
        register("moduleRules") {
            id = libs.plugins.potoq.module.rules.get().pluginId
            implementationClass = "ModuleRulesConventionPlugin"
        }
        register("qnnPackaging") {
            id = libs.plugins.potoq.qnn.packaging.get().pluginId
            implementationClass = "QnnPackagingConventionPlugin"
        }
        register("networkIsolation") {
            id = libs.plugins.potoq.network.isolation.get().pluginId
            implementationClass = "NetworkIsolationConventionPlugin"
        }
    }
}
