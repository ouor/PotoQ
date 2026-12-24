package app.potoq.core.ml.runtime

import android.content.Context
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.common.modelfiles.InstalledModelBundle
import app.potoq.core.common.modelfiles.ModelAsset
import app.potoq.core.common.modelfiles.ModelFileProblem
import app.potoq.core.common.modelfiles.ModelFiles
import app.potoq.core.ml.ocr.OcrEngine
import app.potoq.core.ml.siglip.ImageEncoder
import app.potoq.core.ml.siglip.TextEncoder
import app.potoq.core.ml.tokenizer.SiglipTokenizer
import app.potoq.core.model.ComputeBackend
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** NPU 성능 모드(QNN RunOptions `qnn.htp_perf_mode`). 분석 정책이 고르고, 검색 질의는 늘 [BURST]. */
enum class HtpPerfMode(val value: String) { BURST("burst"), HIGH_PERFORMANCE("high_performance"), POWER_SAVER("power_saver") }

/**
 * 모델 세션의 단일 소유자(ARCHITECTURE 2.1). 설치된 묶음([ModelFiles.installed])으로 인코더를 필요할 때 열고,
 * 묶음이 바뀌면 모두 닫는다. 모든 추론은 전용 스레드 하나([dispatcher])에서 돈다(NPU 는 동시 실행 이득이 없고
 * 세션은 스레드 안전하게 쓰지 않는다).
 *
 * [backends] = 열린 묶음별 실제 경로("image"/"text"/"ocr"). 코어 C 의 `ModelState.Ready.backends` 가 이것을 읽는다.
 */
@Singleton
class ModelRuntime @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modelFiles: ModelFiles,
) {
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "potoq-npu").apply { isDaemon = true } }
    val dispatcher: CoroutineDispatcher = executor.asCoroutineDispatcher()

    private val lock = Mutex()
    private val env by lazy { QnnEnvironment.from(context) }
    private val factory by lazy { SessionFactory(env) }

    private var bundle: InstalledModelBundle? = null
    private var image: ImageEncoder? = null
    private var text: TextEncoder? = null
    private var ocr: OcrEngine? = null

    private val _backends = MutableStateFlow<Map<String, ComputeBackend>>(emptyMap())
    val backends: StateFlow<Map<String, ComputeBackend>> = _backends.asStateFlow()

    /** 지금 설치된 묶음 id(없으면 null). 벡터 버전 판단용. */
    val bundleId: String? get() = modelFiles.installed.value?.bundleId

    suspend fun image(): ImageEncoder? = open(FAMILY_IMAGE) { b -> image ?: openImage(b).also { image = it } }

    suspend fun text(): TextEncoder? = open(FAMILY_TEXT) { b -> text ?: openText(b).also { text = it } }

    suspend fun ocr(): OcrEngine? = open(FAMILY_OCR) { b -> ocr ?: openOcr(b).also { ocr = it } }

    /** [block] 을 NPU 스레드에서 돈다(인코더 호출은 반드시 이 안에서). */
    suspend fun <T> run(block: () -> T): T = withContext(dispatcher) { block() }

    /** 묶음별로 닫는다(빈 집합 = 전부). 다시 열 수 있다. */
    suspend fun close(families: Set<String> = emptySet()) = lock.withLock {
        withContext(dispatcher) { closeLocked(families.ifEmpty { ALL }) }
    }

    fun runConfig(mode: HtpPerfMode): Map<String, String> =
        if (_backends.value.values.any { it == ComputeBackend.NPU }) mapOf("qnn.htp_perf_mode" to mode.value) else emptyMap()

    private suspend fun <T : AutoCloseable> open(family: String, make: (InstalledModelBundle) -> T): T? = lock.withLock {
        withContext(dispatcher) {
            val current = modelFiles.installed.value
            if (current != bundle) {
                closeLocked(ALL)
                bundle = current
            }
            val b = current ?: return@withContext null
            try {
                make(b).also { enc -> _backends.update { it + (family to backendOf(enc)) } }
            } catch (e: OrtNativeException) {
                // CPU 로도 못 열면 파일 문제로 본다(NPU 실패는 SessionFactory 가 CPU 로 넘긴다).
                PotoqLog.w(TAG) { "$family: open failed (${e.code}) ${e.message}" }
                modelFiles.reportUnusable(assetOf(family), ModelFileProblem.CORRUPT, "ort ${e.code}")
                null
            } catch (e: java.io.IOException) {
                PotoqLog.w(TAG) { "$family: missing file ${e.message}" }
                modelFiles.reportUnusable(assetOf(family), ModelFileProblem.MISSING, e::class.simpleName ?: "io")
                null
            }
        }
    }

    private fun closeLocked(families: Set<String>) {
        if (FAMILY_IMAGE in families) { image?.close(); image = null }
        if (FAMILY_TEXT in families) { text?.close(); text = null }
        if (FAMILY_OCR in families) { ocr?.close(); ocr = null }
        _backends.update { it - families }
    }

    private fun selfTest(b: InstalledModelBundle, dict: List<String>? = null) = SelfTest(b.file(ModelAsset.SELFTEST_DIR), dict)

    private fun bundleKey(b: InstalledModelBundle) = b.manifestSha256

    private fun openImage(b: InstalledModelBundle): ImageEncoder {
        val st = selfTest(b)
        val s = factory.open(ModelKind.IMAGE, requireFile(b, ModelAsset.IMAGE_ENCODER), bundleKey(b)) { st.cosine(ModelKind.IMAGE, it) }
        return ImageEncoder(s)
    }

    private fun openText(b: InstalledModelBundle): TextEncoder {
        val st = selfTest(b)
        val table = TextEncoder.TokenTable.open(requireFile(b, ModelAsset.TOKEN_EMBED_I8), requireFile(b, ModelAsset.TOKEN_EMBED_I8_SCALE))
        val tok = SiglipTokenizer.load(requireFile(b, ModelAsset.TOKENIZER))
        val s = try {
            factory.open(ModelKind.TEXT, requireFile(b, ModelAsset.TEXT_ENCODER_BODY), bundleKey(b)) { st.cosine(ModelKind.TEXT, it) }
        } catch (t: Throwable) {
            tok.close()
            throw t
        }
        return TextEncoder(s, tok, table, b.textEmbed)
    }

    private fun openOcr(b: InstalledModelBundle): OcrEngine {
        val dict = requireFile(b, ModelAsset.OCR_REC_KOREAN_DICT).readLines()
        val st = selfTest(b, dict)
        val opened = ArrayList<OpenedSession>()
        try {
            val det = factory.open(ModelKind.OCR_DET, requireFile(b, ModelAsset.OCR_DET), bundleKey(b)) { st.cosine(ModelKind.OCR_DET, it) }
                .also { opened += it }
            val recs = ModelKind.recBuckets.associate { (kind, width) ->
                width to factory.open(kind, requireFile(b, ModelAsset.OCR_REC_KOREAN), bundleKey(b)) { st.cosine(kind, it) }
                    .also { opened += it }
            }
            return OcrEngine(det, recs, dict)
        } catch (t: Throwable) {
            opened.forEach { it.close() }
            throw t
        }
    }

    private fun requireFile(b: InstalledModelBundle, asset: ModelAsset): File =
        b.file(asset).also { if (!it.exists()) throw java.io.FileNotFoundException(asset.relativePath) }

    private fun backendOf(enc: AutoCloseable): ComputeBackend = when (enc) {
        is ImageEncoder -> enc.backend
        is TextEncoder -> enc.backend
        is OcrEngine -> enc.backend
        else -> ComputeBackend.CPU
    }

    private fun assetOf(family: String) = when (family) {
        FAMILY_IMAGE -> ModelAsset.IMAGE_ENCODER
        FAMILY_TEXT -> ModelAsset.TEXT_ENCODER_BODY
        else -> ModelAsset.OCR_DET
    }

    companion object {
        const val TAG = "Potoq/ModelRuntime"
        const val FAMILY_IMAGE = "image"
        const val FAMILY_TEXT = "text"
        const val FAMILY_OCR = "ocr"
        val ALL = setOf(FAMILY_IMAGE, FAMILY_TEXT, FAMILY_OCR)
    }
}
