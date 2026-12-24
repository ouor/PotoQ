plugins {
    alias(libs.plugins.potoq.android.library)
    alias(libs.plugins.potoq.hilt)
}

// 코어 A: 벡터 저장소, 글자 색인(FTS 2-gram), 검색 순위, 비슷한 사진, 정리 묶음, QueryParser.
// 순위·묶음·파서는 순수 Kotlin 이라 단위 테스트(JVM)와 PC QA 측정이 같은 코드를 돈다.
dependencies {
    implementation(projects.core.database)
    implementation(projects.core.ml)
    implementation(projects.core.model)
    implementation(projects.core.common)
    implementation(libs.kotlinx.coroutines.core)
}
