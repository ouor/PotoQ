plugins {
    alias(libs.plugins.potoq.android.library.compose)
}

dependencies {
    api(projects.core.designsystem)
    api(projects.core.domain)
    api(projects.core.model)
    implementation(libs.androidx.activity.compose)
    // 미디어 그리드(Paging) · 썸네일(Coil 3, 네트워크 모듈 없음 — ADR-0009)
    api(libs.androidx.paging.compose)
    api(libs.coil.compose)
}
