package app.potoq.core.ml

import app.potoq.core.ml.runtime.ModelKind
import app.potoq.core.ml.runtime.QnnEnvironment
import app.potoq.core.ml.runtime.SelfTest
import app.potoq.core.ml.runtime.SessionFactory
import app.potoq.core.model.ComputeBackend
import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test

/**
 * M1 최우선 검증: 앱 프로세스(targetSdk 36, untrusted_app)에서 S23U NPU 가 실제로 잡히는가, ADSP_LIBRARY_PATH 가 필요한가.
 * 인자: adsp=0|1 (기본 0), clearCache=0|1 (기본 0), kinds=IMAGE,TEXT,...
 */
class NpuProbeTest {
    @Test
    fun npuInAppProcess() {
        val root = TestBundle.requireBundle()
        val adsp = TestBundle.flag("adsp", false)
        val env = QnnEnvironment.from(TestBundle.context, setAdspLibraryPath = adsp)
        if (TestBundle.flag("clearCache", false)) env.cacheRoot.deleteRecursively()
        measure("soc", env.socModel)
        measure("adsp", adsp)
        measure("nativeLibraryDir", env.nativeLibraryDir.list()?.sorted()?.joinToString(",") ?: "-")
        val dict = File(root, "ocr/rec_korean_dict.txt").readLines()
        val selfTest = SelfTest(File(root, "selftest"), dict)
        val factory = SessionFactory(env)
        val kinds = TestBundle.args.getString("kinds")?.split(",")?.map { ModelKind.valueOf(it.trim()) }
            ?: listOf(ModelKind.IMAGE, ModelKind.TEXT)
        for (kind in kinds) {
            val s = factory.open(kind, File(root, kind.asset.relativePath), "selftest") { selfTest.cosine(kind, it) }
            s.use {
                val cos = selfTest.cosine(kind, it.session)
                val t0 = System.nanoTime()
                repeat(20) { _ -> selfTest.cosine(kind, it.session) }
                val avg = (System.nanoTime() - t0) / 20 / 1e6
                measure("${kind.name}.backend", "${it.backend} reason=${it.reason}")
                measure("${kind.name}.timings", it.timings)
                measure("${kind.name}.cos", "%.5f".format(cos))
                measure("${kind.name}.selftestLoopMs", "%.2f".format(avg))
                assertThat(it.backend).isEqualTo(ComputeBackend.NPU)
            }
        }
    }
}
