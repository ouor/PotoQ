import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// 우리 Lint 규칙. 모든 모듈이 lintChecks(project(":lint")) 로 쓴다(potoq.lint 컨벤션).
plugins {
    `java-library`
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

dependencies {
    compileOnly(libs.kotlin.stdlib)
    compileOnly(libs.lint.api)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit)
    testImplementation(libs.lint.checks)
    testImplementation(libs.lint.tests)
}
