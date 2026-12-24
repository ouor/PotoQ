plugins {
    alias(libs.plugins.potoq.android.test)
}

// Macrobenchmark·Baseline Profile (코어 C, M4 본격화). M0 은 빌드되는 뼈대만.
android {
    targetProjectPath = ":app"
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

dependencies {
    implementation(libs.androidx.benchmark.macro)
    implementation(libs.androidx.test.ext.junit)
}
