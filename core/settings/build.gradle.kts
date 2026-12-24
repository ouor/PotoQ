plugins {
    alias(libs.plugins.potoq.android.library)
    alias(libs.plugins.potoq.hilt)
}

// 코어 C: DataStore 설정(ARCHITECTURE 4.3 filesDir/datastore/settings.preferences_pb).
dependencies {
    implementation(projects.core.model)
    implementation(projects.core.common)
    api(libs.androidx.datastore.preferences)
}
