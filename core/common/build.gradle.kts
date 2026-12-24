plugins {
    alias(libs.plugins.potoq.jvm.library)
    alias(libs.plugins.potoq.hilt)
}

dependencies {
    api(libs.kotlinx.coroutines.core)
}
