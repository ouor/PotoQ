plugins {
    alias(libs.plugins.potoq.android.test)
}

// Macrobenchmark(코어 C, M4): :app 의 benchmark 변형(디버그 아님, profileable)을 잰다.
// 실행: ./gradlew :benchmark:connectedBenchmarkAndroidTest  (ANDROID_SERIAL 로 기기 지정)
android {
    targetProjectPath = ":app"
    experimentalProperties["android.experimental.self-instrumenting"] = true

    buildTypes {
        create("benchmark") {
            isDebuggable = true // 테스트 APK 자체는 디버그 가능해도 된다(측정 대상은 :app benchmark)
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
}

// benchmark 변형만 만든다(:app debug 를 재면 숫자가 의미 없다).
androidComponents {
    beforeVariants { it.enable = it.buildType == "benchmark" }
}

dependencies {
    implementation(libs.androidx.benchmark.macro)
    implementation(libs.androidx.test.ext.junit)
}
