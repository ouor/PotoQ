plugins {
    alias(libs.plugins.potoq.android.library)
    alias(libs.plugins.potoq.hilt)
}

// 코어 C: AnalysisEngine 실행기(앱 안·WorkManager), 발열 정책, 진행률.
dependencies {
    implementation(projects.core.ml)
    implementation(projects.core.index)
    implementation(projects.core.media)
    implementation(projects.core.database)
    implementation(projects.core.model)
    implementation(projects.core.common)
}
