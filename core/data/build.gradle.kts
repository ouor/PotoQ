plugins {
    alias(libs.plugins.potoq.android.library)
    alias(libs.plugins.potoq.hilt)
    alias(libs.plugins.potoq.qnn.packaging) // 기기 테스트 APK(CocoHit10Test)가 NPU 를 쓰도록 QNN so 를 파일로 푼다
}

// 도메인 리포지토리 실제 구현 + Hilt 바인딩(@RealImpl). 구현이 생기면 여기서 @Binds @RealImpl 로 등록한다.
dependencies {
    api(projects.core.domain)
    implementation(projects.core.database)
    implementation(projects.core.media)
    implementation(projects.core.index)
    implementation(projects.core.ml)
    implementation(projects.core.analysis)
    implementation(projects.core.download)
    implementation(projects.core.settings)
    implementation(projects.core.model)
    implementation(projects.core.common)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.truth)
    androidTestImplementation(libs.androidx.paging.testing)
    androidTestImplementation(projects.core.testing)
}
