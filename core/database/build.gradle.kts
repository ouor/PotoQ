plugins {
    alias(libs.plugins.potoq.android.library)
    alias(libs.plugins.potoq.hilt)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// 코어 B 소유: Room DB(potoq.db). 스키마 규칙: docs/dev/core-b/DATABASE.md
room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(projects.core.model)
    implementation(projects.core.common)

    api(libs.androidx.room.runtime)
    api(libs.androidx.sqlite.bundled)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.sqlite.jdbc)
    testImplementation(projects.core.testing) // 필터 규칙 계약(FilterRuleContract)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.truth)
}
