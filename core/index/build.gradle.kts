plugins {
    alias(libs.plugins.potoq.android.library)
}

// 코어 A: 벡터 저장소, FTS, 검색 순위, 비슷한 사진, 묶음, QueryParser.
dependencies {
    implementation(projects.core.database)
    implementation(projects.core.ml)
    implementation(projects.core.model)
    implementation(projects.core.common)
}
