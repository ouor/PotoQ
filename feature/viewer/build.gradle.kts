plugins {
    alias(libs.plugins.potoq.android.feature)
}

dependencies {
    // 뷰어 확대·서브샘플링(ADR-0009 r2: 원본 content:// 를 Coil 기본 경로로), 동영상(Media3)
    implementation(libs.telephoto.zoomable.image.coil3)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui.compose)
    // 뷰어 진입 전환(NavDisplay.transitionSpec 메타데이터). :app 이 이미 쓰는 라이브러리라 앱 클래스패스는 그대로.
    implementation(libs.androidx.navigation3.ui)
}
