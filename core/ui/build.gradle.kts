plugins {
    alias(libs.plugins.potoq.android.library.compose)
}

dependencies {
    api(projects.core.designsystem)
    api(projects.core.domain)
    api(projects.core.model)
    implementation(libs.androidx.activity.compose)
}
