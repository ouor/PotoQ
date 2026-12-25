plugins {
    alias(libs.plugins.potoq.android.feature)
}

dependencies {
    // 결과 수 줄 Compose UI 시험(B-m26, 글자 200%). 시험 APK 에만 들어간다(앱 클래스패스·매니페스트 그대로).
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.compose.ui.test.manifest)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
