plugins {
    alias(libs.plugins.potoq.android.library)
}

// 코어 B: MediaStore 동기화, 휴지통·즐겨찾기 요청, 썸네일 Fetcher, 디코더.
dependencies {
    implementation(projects.core.database)
    implementation(projects.core.model)
    implementation(projects.core.common)
}
