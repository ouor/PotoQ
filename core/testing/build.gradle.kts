plugins {
    alias(libs.plugins.potoq.jvm.library)
    alias(libs.plugins.potoq.hilt)
}

// Fake 구현 + 계약 테스트 기반 클래스. 디버그 앱(가짜 데이터)과 모든 모듈의 테스트가 쓴다.
// 계약 기반 클래스의 테스트 라이브러리는 compileOnly: 쓰는 쪽 testImplementation 에 이미 있다(potoq 컨벤션).
dependencies {
    api(projects.core.domain)
    compileOnly(libs.junit)
    compileOnly(libs.kotlinx.coroutines.test)
    compileOnly(libs.turbine)
    compileOnly(libs.truth)
    compileOnly(libs.androidx.paging.testing)
}
