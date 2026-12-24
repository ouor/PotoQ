plugins {
    alias(libs.plugins.potoq.android.library.compose)
}

dependencies {
    api(libs.androidx.compose.foundation)
    api(libs.androidx.compose.material3)
    api(libs.androidx.compose.ui)
    // Material Symbols Rounded 대응 글리프(DESIGN_SYSTEM 6장). 릴리스에서는 R8 이 쓰지 않는 아이콘을 지운다.
    api(libs.androidx.compose.material.icons.extended)
}
