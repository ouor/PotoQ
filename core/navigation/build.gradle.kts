plugins {
    alias(libs.plugins.potoq.android.library)
    alias(libs.plugins.kotlin.serialization)
}

// 화면 키(NavKey) 전부 + 진입 등록 인터페이스(ADR-0011). navigation3-runtime, kotlinx-serialization, coroutines-core(Flow) 만 의존.
dependencies {
    api(libs.androidx.navigation3.runtime)
    api(libs.kotlinx.serialization.core)
    api(libs.kotlinx.coroutines.core)
}
