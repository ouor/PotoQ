plugins {
    alias(libs.plugins.potoq.android.library)
}

// 코어 C: DataStore 설정.
dependencies {
    implementation(projects.core.model)
    implementation(projects.core.common)
}
