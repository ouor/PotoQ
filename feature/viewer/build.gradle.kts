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
    // 확대 비율 표지 Compose UI 시험(B-M7). 시험 APK 에만 들어간다(앱 클래스패스·매니페스트 그대로).
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.compose.ui.test.manifest)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    // 실제 미디어 시험(realmedia): 앱과 같은 Coil 로더 설정(MediaThumbnails.newImageLoader)과 움직이는 사진 판별기(MotionProbe).
    // 시험 APK 에만 들어간다(feature 본체는 core:media 에 기대지 않는다).
    androidTestImplementation(projects.core.media)
}
