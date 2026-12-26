import java.util.Properties

plugins {
    alias(libs.plugins.potoq.android.application)
    alias(libs.plugins.potoq.hilt)
}

// 릴리스 서명(signing/SIGNING.md). release.p12, keystore.properties 는 git 밖. 없으면 릴리스는 서명 없이 빌드된다.
val ksProps = Properties().apply {
    rootDir.resolve("signing/keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "app.potoq"

    signingConfigs {
        create("release") {
            storeFile = rootDir.resolve("signing/release.p12")
            storeType = "PKCS12"
            storePassword = ksProps.getProperty("storePassword")
            keyAlias = "release"
            keyPassword = ksProps.getProperty("storePassword")
        }
    }

    defaultConfig {
        applicationId = "com.ouor.potoq"
        versionCode = 900
        versionName = "0.9.0"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            // M4(코어 C): R8 축소·난독화 + 리소스 축소. 네트워크 검사는 R8 매핑으로 살아남은 클래스만 위반으로 본다(verifyNetworkIsolation<Variant>).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (rootDir.resolve("signing/release.p12").exists() && ksProps.getProperty("storePassword") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        // :benchmark 용(코어 C): 릴리스와 같은 코드·검사, 디버그 서명, profileable. 출시물이 아니다.
        create("benchmark") {
            initWith(getByName("release"))
            applicationIdSuffix = ".bench"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            isDebuggable = false
        }
    }
    // 릴리스 DI·초기화를 그대로 쓰고, src/benchmark 는 측정용 초기화만 더한다.
    sourceSets.getByName("benchmark").kotlin.directories.add("src/release/kotlin")
}

// 릴리스 runtimeClasspath 기준선(ARCHITECTURE 3.2). 새 라이브러리가 들어오면 리뷰에 드러난다.
// 갱신: ./gradlew :app:dependencyGuardBaseline
dependencyGuard {
    configuration("releaseRuntimeClasspath")
}

dependencies {
    implementation(projects.feature.onboarding)
    implementation(projects.feature.photos)
    implementation(projects.feature.viewer)
    implementation(projects.feature.search)
    implementation(projects.feature.similar)
    implementation(projects.feature.albums)
    implementation(projects.feature.basket)
    implementation(projects.feature.cleanup)
    implementation(projects.feature.settings)

    implementation(projects.core.navigation)
    implementation(projects.core.designsystem)
    implementation(projects.core.ui)
    implementation(projects.core.domain)
    implementation(projects.core.common)
    implementation(projects.core.data)
    implementation(projects.core.media) // 썸네일 Fetcher(MediaThumbnails), 동기화(MediaSyncController)
    // Baseline Profile(app/src/main/baseline-prof.txt)을 사이드로드·GitHub 릴리스 설치 뒤에도 컴파일한다(코어 C, M4). 원래 전이 의존성이던 것을 명시.
    implementation(libs.androidx.profileinstaller)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.coil.compose)
    implementation(libs.androidx.paging.compose)

    // 디버그 빌드만: 가짜 데이터(디버그 메뉴에서 실제/가짜 전환). 릴리스 APK 에는 없다.
    debugImplementation(projects.core.testing)
}
