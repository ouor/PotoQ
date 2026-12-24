plugins {
    alias(libs.plugins.potoq.android.library)
}

// 코어 B 소유: Room DB(potoq.db). M0 에서는 뼈대만.
dependencies {
    implementation(projects.core.model)
    implementation(projects.core.common)
}
