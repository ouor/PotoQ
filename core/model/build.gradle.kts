plugins {
    alias(libs.plugins.potoq.jvm.library)
    alias(libs.plugins.kotlin.serialization)
}

// 도메인 모델(순수 Kotlin). Android·Room·ORT 타입 금지(ARCHITECTURE 3.2 규칙 2).
// kotlinx-serialization: 화면 키에 넣을 필터·질의를 문자열로 바꾸는 데만 쓴다(ADR-0011 "키에는 원시값만").
dependencies {
    api(libs.kotlinx.serialization.json)
}
