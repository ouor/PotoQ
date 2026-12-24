plugins {
    alias(libs.plugins.potoq.android.library)
}

// 코어 C: 앱의 유일한 네트워크 모듈(ADR-0007). core:common 외 의존 금지, 의존받는 것도 core:data·app 뿐.
dependencies {
    implementation(projects.core.common)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.android)
}
