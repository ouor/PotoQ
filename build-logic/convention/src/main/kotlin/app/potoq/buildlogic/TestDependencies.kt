package app.potoq.buildlogic

import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies

/** 모든 모듈의 단위 테스트 기본 묶음. */
internal fun Project.configureTestDependencies() {
    dependencies {
        "testImplementation"(libs.lib("junit"))
        "testImplementation"(libs.lib("kotlin-test"))
        "testImplementation"(libs.lib("truth"))
        "testImplementation"(libs.lib("turbine"))
        "testImplementation"(libs.lib("kotlinx-coroutines-test"))
        "testImplementation"(libs.lib("androidx-paging-testing"))
    }
}
