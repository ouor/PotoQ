// 모든 플러그인을 루트 클래스패스에 한 번 올려 모듈마다 버전이 어긋나지 않게 한다(nowinandroid 방식).
// 루트는 다른 모듈의 설정을 읽지 않는다(isolated projects). 검사는 각 모듈 컨벤션 플러그인이 자기 모듈만 한다.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.android.lint) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.room) apply false
    alias(libs.plugins.baselineprofile) apply false
    alias(libs.plugins.dependencyGuard) apply false
}
