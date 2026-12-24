plugins {
    alias(libs.plugins.potoq.android.library)
}

// 코어 A: ModelRuntime(ORT QNN), SigLIP2, 토크나이저 JNI, OCR. 네트워크·DB 없음.
dependencies {
    implementation(projects.core.model)
    implementation(projects.core.common)
}
