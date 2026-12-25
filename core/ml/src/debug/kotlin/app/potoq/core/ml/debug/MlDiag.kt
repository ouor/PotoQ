package app.potoq.core.ml.debug

import android.os.Build
import app.potoq.core.common.diag.DiagStateSection
import app.potoq.core.common.modelfiles.ModelFiles
import app.potoq.core.ml.runtime.ModelRuntime
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Inject

/**
 * `state` 의 ml 단락(ADR-0012, ARCHITECTURE 13.3): 묶음·manifest 해시, 모델 묶음별 NPU/CPU·사유·오류 횟수, 모델별 열기 요약(ctx 캐시 키).
 * 경로는 내지 않는다(ctx 는 캐시 폴더 이름만).
 */
class MlStateSection @Inject constructor(
    private val runtime: ModelRuntime,
    private val files: ModelFiles,
) : DiagStateSection {
    override val title = "ml"

    override suspend fun lines(): List<String> {
        val b = files.installed.value
        val backends = runtime.backends.value
        val errors = runtime.runErrorCounts
        val cpuOnly = runtime.cpuOnlyFamilies
        return buildList {
            add("soc=${Build.SOC_MODEL} bundle=${b?.bundleId ?: "none"} manifest=${b?.manifestSha256?.take(12) ?: "-"}")
            for (f in ModelRuntime.ALL.sorted()) {
                add("$f: ${backends[f] ?: "closed"} runErrors=${errors[f] ?: 0}${if (f in cpuOnly) " cpuOnly" else ""}")
            }
            runtime.sessionNotes.toSortedMap().forEach { (kind, note) -> add("  ${kind.name}: $note") }
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class MlDiagModule {
    @Binds @IntoSet abstract fun state(s: MlStateSection): DiagStateSection
}
