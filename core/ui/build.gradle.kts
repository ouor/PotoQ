plugins {
    alias(libs.plugins.potoq.android.library.compose)
    alias(libs.plugins.potoq.hilt) // @Inject 생성자(selection/SelectionActions)
}

dependencies {
    api(projects.core.designsystem)
    api(projects.core.domain)
    api(projects.core.model)
    api(libs.androidx.activity.compose)
    // 미디어 그리드(Paging) · 썸네일(Coil 3, 네트워크 모듈 없음 — ADR-0009)
    api(libs.androidx.paging.compose)
    api(libs.coil.compose)
    // 컨테이너 변형: 항목마다의 AnimatedContentScope(LocalNavAnimatedContentScope).
    implementation(libs.androidx.navigation3.ui)
}
