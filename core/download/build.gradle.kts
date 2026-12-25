plugins {
    alias(libs.plugins.potoq.android.library)
    alias(libs.plugins.potoq.hilt)
    alias(libs.plugins.room)
}

// 코어 C: 앱의 유일한 네트워크 모듈(ADR-0007). core:common 외 의존 금지, 의존받는 것도 core:data·app 뿐.
android {
    testOptions.unitTests.isReturnDefaultValues = true
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(projects.core.common)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.sqlite.bundled)
    implementation(libs.androidx.work.runtime)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.okhttp.mockwebserver)

    androidTestImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.truth)
}
