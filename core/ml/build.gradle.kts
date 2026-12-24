plugins {
    alias(libs.plugins.potoq.android.library)
    alias(libs.plugins.potoq.hilt)
}

// ORT: AAR 에서 libonnxruntime.so 와 헤더만 꺼내 쓴다(ADR-0001 보완, docs/dev/core-a/M1-npu.md).
//  - Java API 는 UINT16 텐서를 못 만든다 → C++ API(potoq_ort.cpp).
//  - AAR 의 Java 부분은 1DS 텔레메트리(ai.onnxruntime.TelemetryInitializer ContentProvider + HttpURLConnection,
//    INTERNET 권한)를 앱 시작 때 켠다 → 네트워크 격리(ADR-0007) 위반이라 AAR 를 의존성으로 넣지 않는다.
val ortAar: Configuration by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}
val ortDir = layout.buildDirectory.dir("ort-aar")

// 코어 A: ModelRuntime(ORT QNN), SigLIP2 인코더, 토크나이저 JNI(Rust), OCR, 벡터 커널(C++). 네트워크·DB 없음.
android {
    defaultConfig {
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild {
            cmake {
                // libonnxruntime.so 가 c++_shared 를 쓰지 않으므로 우리 so 는 정적 STL.
                arguments += listOf("-DANDROID_STL=c++_static", "-DORT_DIR=${ortDir.get().asFile.absolutePath.replace('\\', '/')}")
            }
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    ndkVersion = "28.2.13676358"
    sourceSets["main"].jniLibs.directories.add(layout.buildDirectory.dir("rust/jniLibs").get().asFile.path)
    sourceSets["main"].jniLibs.directories.add(layout.buildDirectory.dir("ort-aar/jni").get().asFile.path)
    packaging {
        jniLibs {
            // ARCHITECTURE 2.1: Skel 은 nativeLibraryDir 에 파일로 풀려야 DSP(FastRPC)가 읽는다(기기 테스트 APK).
            useLegacyPackaging = true
            excludes += QnnPackaging.excludes
        }
    }
}

dependencies {
    implementation(projects.core.model)
    implementation(projects.core.common)
    ortAar(libs.onnxruntime.android.qnn) { artifact { type = "aar" } }
    implementation(libs.qnn.runtime)
    implementation(libs.kotlinx.coroutines.android)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.truth)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}

/** APK 에 넣지 않는 QNN so(ARCHITECTURE 2.1). 앱 모듈에도 같은 목록이 필요하다. */
object QnnPackaging {
    val excludes = listOf(
        "**/libQnnDsp*.so", "**/libQnnGpu*.so", "**/libQnnCpu.so", "**/libQnnSaver.so",
        "**/libQnnHtpV68*.so", "**/libQnnHtpV69*.so", "**/libQnnHtpV85*.so",
    )
}

// ---- Rust 토크나이저(libpotoq_tok.so): cargo-ndk 로 arm64-v8a 빌드 ----
val rustDir = layout.projectDirectory.dir("src/main/rust")
val rustOut = layout.buildDirectory.dir("rust/jniLibs")
val cargoNdk = tasks.register<Exec>("cargoNdkBuild") {
    group = "build"
    description = "Builds libpotoq_tok.so with cargo-ndk (arm64-v8a)."
    workingDir = rustDir.asFile
    inputs.files(fileTree(rustDir) { exclude("target/**") })
    outputs.dir(rustOut)
    val ndkDir = androidComponents.sdkComponents.ndkDirectory
    doFirst { environment("ANDROID_NDK_HOME", ndkDir.get().asFile.absolutePath) }
    commandLine(
        "cargo", "ndk", "-t", "arm64-v8a", "-P", "34", "-o", rustOut.get().asFile.absolutePath,
        "build", "--release",
    )
}
abstract class ExtractOrtAar : DefaultTask() {
    @get:InputFiles abstract val aar: ConfigurableFileCollection
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
    @get:Inject abstract val archives: ArchiveOperations
    @get:Inject abstract val fs: FileSystemOperations

    @TaskAction
    fun extract() {
        fs.sync {
            aar.forEach { from(archives.zipTree(it)) }
            include("headers/**", "jni/arm64-v8a/libonnxruntime.so")
            into(outputDir)
        }
    }
}
val extractOrtAar = tasks.register<ExtractOrtAar>("extractOrtAar") {
    aar.from(ortAar)
    outputDir.set(ortDir)
}
tasks.named("preBuild") { dependsOn(cargoNdk, extractOrtAar) }
tasks.configureEach { if (name.startsWith("configureCMake") || name.startsWith("buildCMake")) dependsOn(extractOrtAar) }
