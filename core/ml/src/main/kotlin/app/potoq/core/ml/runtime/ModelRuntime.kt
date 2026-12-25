package app.potoq.core.ml.runtime

import android.content.Context
import android.graphics.Bitmap
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.common.modelfiles.InstalledModelBundle
import app.potoq.core.common.modelfiles.ModelAsset
import app.potoq.core.common.modelfiles.ModelFileProblem
import app.potoq.core.common.modelfiles.ModelFiles
import app.potoq.core.ml.api.HtpPerfMode
import app.potoq.core.ml.api.ImageEmbedder
import app.potoq.core.ml.api.ModelStatus
import app.potoq.core.ml.api.Priority
import app.potoq.core.ml.api.TextEmbedder
import app.potoq.core.ml.api.TextRecognizer
import app.potoq.core.ml.ocr.NpuCalls
import app.potoq.core.ml.ocr.OcrEngine
import app.potoq.core.ml.ocr.OcrLine
import app.potoq.core.ml.siglip.ImageEncoder
import app.potoq.core.ml.siglip.TextEncoder
import app.potoq.core.ml.tokenizer.SiglipTokenizer
import app.potoq.core.model.ComputeBackend
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 모델 세션의 단일 소유자(ARCHITECTURE 2.1, 12.2-2·12.2-5 r5). 바깥 모듈은 포트([ImageEmbedder]·[TextEmbedder]·
 * [TextRecognizer]·[ModelStatus])로만 쓴다.
 *
 * - 모든 추론은 NPU 스레드 하나([NpuDispatcher])에서 돈다. 호출 하나 = 그림 한 장·질의 하나·OCR 검출 조각 하나·줄 하나라서
 *   한 블록이 수십 ms 를 넘지 않고, 사용자 질의([Priority.QUERY])가 대기 중인 분석 호출보다 먼저 돈다.
 * - 묶음(image/text/ocr)마다 잠금이 따로다. 한 묶음을 쓰는 동안 그 묶음만 닫히지 않는다(OCR 이 길어도 검색 질의는 text 묶음).
 * - 실행 중 ORT 오류: 그 묶음을 닫는다(다음 호출 때 다시 만든다). 같은 묶음에서 두 번째면 CPU 로만 연다(2.1). 예외는 그대로
 *   던져 호출한 쪽이 다시 시도할 수 있는 실패로 기록한다.
 * - 설치 묶음이 바뀌면 묶음별로 다음 호출 때 닫고 새로 연다.
 *
 * [backends] = 열린 묶음별 실제 경로. 코어 C 의 `ModelState.Ready.backends` 가 이것을 읽는다.
 */
@Singleton
class ModelRuntime(
    private val context: Context,
    private val modelFiles: ModelFiles,
    /** 시험용: NPU 를 시도하지 않고 CPU 로만 연다(CPU 경로 품질 측정). */
    private val forceCpu: Boolean,
) : ModelStatus, ImageEmbedder, TextEmbedder, TextRecognizer {
    @Inject constructor(@ApplicationContext context: Context, modelFiles: ModelFiles) : this(context, modelFiles, forceCpu = false)

    private val npu = NpuDispatcher("potoq-npu")

    private val env by lazy { QnnEnvironment.from(context) }
    private val notes = java.util.concurrent.ConcurrentHashMap<ModelKind, String>()
    private val factory by lazy { SessionFactory(env, notes = notes) }

    private val locks = ALL.associateWith { Mutex() }
    private val openedFor = java.util.concurrent.ConcurrentHashMap<String, InstalledModelBundle>()
    private val runErrors = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val cpuOnly: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    @Volatile private var cpuOnlyFor: InstalledModelBundle? = null

    @Volatile private var image: ImageEncoder? = null
    @Volatile private var text: TextEncoder? = null
    @Volatile private var ocr: OcrEngine? = null

    private val _backends = MutableStateFlow<Map<String, ComputeBackend>>(emptyMap())
    override val backends: StateFlow<Map<String, ComputeBackend>> = _backends.asStateFlow()

    /** 디버그 `state`: 모델별 마지막 열기 요약, 실행 오류 횟수, CPU 로만 쓰는 묶음. */
    internal val sessionNotes: Map<ModelKind, String> get() = notes.toMap()
    internal val runErrorCounts: Map<String, Int> get() = runErrors.toMap()
    internal val cpuOnlyFamilies: Set<String> get() = cpuOnly.toSet()

    /** 지금 설치된 묶음 id(없으면 null). */
    val bundleId: String? get() = modelFiles.installed.value?.bundleId

    override val bundleKey: String? get() = modelFiles.installed.value?.manifestSha256

    // ── 포트 ──────────────────────────────────────────────

    override suspend fun warmUp() {
        openImage()
        openText()
        openOcr()
    }

    override suspend fun openImage(): ComputeBackend? = family(FAMILY_IMAGE) { image()?.backend }

    override suspend fun embedImages(images: List<Bitmap>, mode: HtpPerfMode, priority: Priority): List<FloatArray>? =
        family(FAMILY_IMAGE) {
            val enc = image() ?: return@family null
            val cfg = runConfig(mode)
            val t0 = System.nanoTime()
            guarded(FAMILY_IMAGE) { images.map { b -> npu.call(priority) { enc.embed(b, cfg) } } }
                .also { PotoqLog.d(TAG) { "image embed n=${images.size} ${elapsedMs(t0)}ms ${enc.backend} $priority $mode" } }
        }

    override suspend fun closeImage() = close(setOf(FAMILY_IMAGE))

    override suspend fun openText(): ComputeBackend? = family(FAMILY_TEXT) { text()?.backend }

    override suspend fun embedText(text: String, mode: HtpPerfMode, priority: Priority): FloatArray? =
        family(FAMILY_TEXT) {
            val enc = text() ?: return@family null
            val cfg = runConfig(mode)
            val t0 = System.nanoTime()
            guarded(FAMILY_TEXT) { npu.call(priority) { enc.embed(text, cfg) } }
                .also { PotoqLog.d(TAG) { "text embed ${elapsedMs(t0)}ms ${enc.backend} $priority" } }
        }

    override suspend fun openOcr(): ComputeBackend? = family(FAMILY_OCR) { ocr()?.backend }

    override suspend fun recognize(image: Bitmap, mode: HtpPerfMode): List<OcrLine>? =
        family(FAMILY_OCR) {
            val eng = ocr() ?: return@family null
            val cfg = runConfig(mode)
            val calls = object : NpuCalls {
                override suspend fun <T> call(block: () -> T): T = npu.call(Priority.ANALYSIS, block)
            }
            val t0 = System.nanoTime()
            guarded(FAMILY_OCR) { eng.read(image, cfg, calls) }
                .also { PotoqLog.d(TAG) { "ocr ${image.width}x${image.height} lines=${it.size} ${elapsedMs(t0)}ms ${eng.backend}" } }
        }

    override suspend fun closeOcr() = close(setOf(FAMILY_OCR))

    // ── 내부(같은 모듈의 시험도 쓴다) ──────────────────────

    /** 묶음별로 닫는다(빈 집합 = 전부). 다시 열 수 있다. */
    suspend fun close(families: Set<String> = emptySet()) {
        for (f in families.ifEmpty { ALL }) locks.getValue(f).withLock { npu.run { closeFamily(f) } }
    }

    /** [block] 을 NPU 스레드에서 돈다(시험용). */
    internal suspend fun <T> run(block: () -> T): T = npu.call(Priority.ANALYSIS, block)

    internal suspend fun image(): ImageEncoder? = open(FAMILY_IMAGE, { image }) { b, cpu -> openImage(b, cpu).also { image = it } }

    internal suspend fun text(): TextEncoder? = open(FAMILY_TEXT, { text }) { b, cpu -> openText(b, cpu).also { text = it } }

    internal suspend fun ocr(): OcrEngine? = open(FAMILY_OCR, { ocr }) { b, cpu -> openOcr(b, cpu).also { ocr = it } }

    fun runConfig(mode: HtpPerfMode): Map<String, String> =
        if (_backends.value.values.any { it == ComputeBackend.NPU }) mapOf("qnn.htp_perf_mode" to mode.value) else emptyMap()

    private suspend fun <T> family(f: String, block: suspend () -> T): T = locks.getValue(f).withLock { block() }

    /** 실행 중 ORT 오류: 닫고(다음에 다시 만든다), 두 번째면 그 묶음은 CPU 로만(같은 설치 묶음 동안). 그 묶음 잠금 안에서 부른다. */
    private suspend fun <T> guarded(f: String, block: suspend () -> T): T = try {
        block()
    } catch (e: OrtNativeException) {
        val n = (runErrors[f] ?: 0) + 1
        runErrors[f] = n
        if (n >= 2) cpuOnly += f
        PotoqLog.w(TAG) { "$f: run failed (${e.code}) #$n → ${if (n >= 2) "CPU" else "rebuild"}" }
        npu.run { closeFamily(f) }
        throw e
    }

    /** [f] 의 잠금 안에서 부른다. */
    private suspend fun <T : AutoCloseable> open(f: String, current: () -> T?, make: (InstalledModelBundle, String?) -> T): T? {
        val installed = modelFiles.installed.value
        // 이미 열려 있으면 NPU 큐를 거치지 않는다(질의가 분석 뒤에 줄 서지 않게).
        if (installed != null && openedFor[f] == installed && cpuOnlyFor == installed) current()?.let { return it }
        var problem: Pair<ModelFileProblem, String>? = null
        val opened = npu.run {
            if (cpuOnlyFor != installed) {
                cpuOnly.clear()
                runErrors.clear()
                cpuOnlyFor = installed
            }
            if (openedFor[f] != installed) closeFamily(f)
            val b = installed ?: return@run null
            current()?.let { return@run it }
            try {
                val t0 = System.nanoTime()
                make(b, if (forceCpu) "forced" else if (f in cpuOnly) "runtime errors" else null).also { enc ->
                    openedFor[f] = b
                    _backends.update { it + (f to backendOf(enc)) }
                    PotoqLog.i(TAG) { "$f: open ${backendOf(enc)} ${elapsedMs(t0)}ms bundle ${b.manifestSha256.take(12)}" }
                }
            } catch (e: OrtNativeException) {
                // CPU 로도 못 열면 파일 문제로 본다(NPU 실패는 SessionFactory 가 CPU 로 넘긴다).
                PotoqLog.w(TAG) { "$f: open failed (${e.code}) ${e.message}" }
                problem = ModelFileProblem.CORRUPT to "ort ${e.code}"
                null
            } catch (e: java.io.IOException) {
                PotoqLog.w(TAG) { "$f: missing file ${e.message?.substringAfterLast('/')}" }
                problem = ModelFileProblem.MISSING to (e::class.simpleName ?: "io")
                null
            }
        }
        problem?.let { (p, d) -> modelFiles.reportUnusable(assetOf(f), p, d) }
        return opened
    }

    private fun closeFamily(f: String) {
        when (f) {
            FAMILY_IMAGE -> { image?.close(); image = null }
            FAMILY_TEXT -> { text?.close(); text = null }
            FAMILY_OCR -> { ocr?.close(); ocr = null }
        }
        if (openedFor.remove(f) != null) PotoqLog.d(TAG) { "$f: closed" }
        _backends.update { it - f }
    }

    private fun selfTest(b: InstalledModelBundle, dict: List<String>? = null) = SelfTest(b.file(ModelAsset.SELFTEST_DIR), dict)

    private fun bundleKey(b: InstalledModelBundle) = b.manifestSha256

    private fun openImage(b: InstalledModelBundle, cpu: String?): ImageEncoder {
        val st = selfTest(b)
        val s = factory.open(ModelKind.IMAGE, requireFile(b, ModelAsset.IMAGE_ENCODER), bundleKey(b), cpuReason = cpu) { st.cosine(ModelKind.IMAGE, it) }
        return ImageEncoder(s)
    }

    private fun openText(b: InstalledModelBundle, cpu: String?): TextEncoder {
        val st = selfTest(b)
        val table = TextEncoder.TokenTable.open(requireFile(b, ModelAsset.TOKEN_EMBED_I8), requireFile(b, ModelAsset.TOKEN_EMBED_I8_SCALE))
        val tok = SiglipTokenizer.load(requireFile(b, ModelAsset.TOKENIZER))
        val s = try {
            factory.open(ModelKind.TEXT, requireFile(b, ModelAsset.TEXT_ENCODER_BODY), bundleKey(b), cpuReason = cpu) { st.cosine(ModelKind.TEXT, it) }
        } catch (t: Throwable) {
            tok.close()
            throw t
        }
        return TextEncoder(s, tok, table, b.textEmbed)
    }

    private fun openOcr(b: InstalledModelBundle, cpu: String?): OcrEngine {
        val dict = requireFile(b, ModelAsset.OCR_REC_KOREAN_DICT).readLines()
        val st = selfTest(b, dict)
        val opened = ArrayList<OpenedSession>()
        try {
            val det = factory.open(ModelKind.OCR_DET, requireFile(b, ModelAsset.OCR_DET), bundleKey(b), cpuReason = cpu) { st.cosine(ModelKind.OCR_DET, it) }
                .also { opened += it }
            val recs = ModelKind.recBuckets.associate { (kind, width) ->
                width to factory.open(kind, requireFile(b, ModelAsset.OCR_REC_KOREAN), bundleKey(b), cpuReason = cpu) { st.cosine(kind, it) }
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
        const val TAG = "Ml"
        const val FAMILY_IMAGE = "image"
        const val FAMILY_TEXT = "text"
        const val FAMILY_OCR = "ocr"
        val ALL = setOf(FAMILY_IMAGE, FAMILY_TEXT, FAMILY_OCR)
    }
}

/** NPU 스레드 하나 + 우선순위 큐. 같은 우선순위는 들어온 순서. 디스패치마다 문맥의 [Priority] 를 본다. */
internal class NpuDispatcher(name: String) : kotlinx.coroutines.CoroutineDispatcher() {
    private class Task(val pri: Int, val seq: Long, val r: Runnable) : Comparable<Task> {
        override fun compareTo(other: Task) = if (pri != other.pri) pri.compareTo(other.pri) else seq.compareTo(other.seq)
    }

    private class Pri(val p: Priority) : kotlin.coroutines.AbstractCoroutineContextElement(Key) {
        companion object Key : kotlin.coroutines.CoroutineContext.Key<Pri>
    }

    private val queue = java.util.concurrent.PriorityBlockingQueue<Task>()
    private val seq = java.util.concurrent.atomic.AtomicLong()
    private val thread = Thread({
        while (true) {
            val t = queue.take()
            try { t.r.run() } catch (e: Throwable) { PotoqLog.w(ModelRuntime.TAG, e) { "npu task crashed" } }
        }
    }, name).apply { isDaemon = true; start() }

    override fun isDispatchNeeded(context: kotlin.coroutines.CoroutineContext) = Thread.currentThread() !== thread

    override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
        val p = context[Pri]?.p ?: Priority.ANALYSIS
        queue.put(Task(p.ordinal, seq.incrementAndGet(), block))
    }

    suspend fun <T> call(priority: Priority, block: () -> T): T = withContext(this + Pri(priority)) { block() }

    /** 상태 바꾸기(열기·닫기)는 분석 순서로. */
    suspend fun <T> run(block: () -> T): T = call(Priority.ANALYSIS, block)
}

private fun elapsedMs(t0: Long): Long = (System.nanoTime() - t0) / 1_000_000
