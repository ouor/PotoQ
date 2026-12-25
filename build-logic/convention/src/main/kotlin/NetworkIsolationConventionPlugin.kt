import app.potoq.buildlogic.VerifyManifestTask
import app.potoq.buildlogic.VerifyNetworkIsolationTask
import app.potoq.buildlogic.capitalized
import com.android.build.api.artifact.ScopedArtifact
import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.ScopedArtifacts
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.register

/**
 * `:app` 의 네트워크 격리 검사 2종(ADR-0007). 나머지 2종은 모듈 규칙(의존성)과 Lint.
 * - `verify<Variant>Manifest`: 모든 변형. 병합 매니페스트 권한·구성요소 허용 목록·libcdsprpc·allowBackup, 릴리스 cleartext 금지(r4).
 * - `verifyNetworkIsolation<Variant>`: 모든 변형. 금지 패키지(`ai/onnxruntime/`, r4) + 릴리스는 네트워크 API 참조.
 * 둘 다 `package<Variant>` 에 걸려 있어 APK를 만들거나 설치하면 반드시 실행된다.
 */
class NetworkIsolationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            val rootDir = isolated.rootProject.projectDirectory
            extensions.getByType<ApplicationAndroidComponentsExtension>().onVariants { variant ->
                val name = variant.name.capitalized()
                val manifest = tasks.register<VerifyManifestTask>("verify${name}Manifest") {
                    group = "verification"
                    mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                    allowlist.set(rootDir.file("build-logic/permissions-allowlist.txt"))
                    componentsAllowlist.set(rootDir.file("build-logic/components-allowlist.txt"))
                    // 디버그가 아닌 변형(release, benchmark)은 릴리스 규칙으로 검사한다.
                    release.set(variant.buildType != "debug")
                    applicationId.set(variant.applicationId)
                    report.set(layout.buildDirectory.file("reports/network-isolation/${variant.name}-manifest.txt"))
                }
                val gates = mutableListOf<Any>(manifest)
                val bytecode = tasks.register<VerifyNetworkIsolationTask>("verifyNetworkIsolation$name") {
                    group = "verification"
                    allowlist.set(rootDir.file("build-logic/network-allowlist.txt"))
                    checkNetwork.set(variant.buildType != "debug")
                    // M4: 축소 변형은 R8 뒤 남은 것만 판정한다(허용 목록 밖이라도 R8 이 통째로 지운 라이브러리 클래스는 통과).
                    if (variant.isMinifyEnabled) mapping.set(variant.artifacts.get(SingleArtifact.OBFUSCATION_MAPPING_FILE))
                    report.set(layout.buildDirectory.file("reports/network-isolation/${variant.name}-bytecode.txt"))
                }
                variant.artifacts.forScope(ScopedArtifacts.Scope.ALL)
                    .use(bytecode)
                    .toGet(
                        ScopedArtifact.CLASSES,
                        VerifyNetworkIsolationTask::allJars,
                        VerifyNetworkIsolationTask::allDirectories,
                    )
                gates += bytecode
                tasks.matching { it.name == "package$name" || it.name == "check" }.configureEach { dependsOn(gates) }
            }
        }
    }
}
