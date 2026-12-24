plugins {
    alias(libs.plugins.potoq.android.library)
    alias(libs.plugins.potoq.hilt)
}

// 코어 B: MediaStore 동기화, 휴지통·즐겨찾기 요청, 썸네일 Fetcher, 디코더, 공유·PDF·EXIF 제거.
dependencies {
    api(projects.core.database)
    api(projects.core.model)
    api(projects.core.common)

    api(libs.coil.core)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.core.ktx)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.truth)
}
