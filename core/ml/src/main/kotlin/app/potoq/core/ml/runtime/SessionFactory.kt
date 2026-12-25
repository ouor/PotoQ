package app.potoq.core.ml.runtime

import app.potoq.core.common.log.PotoqLog
import app.potoq.core.model.ComputeBackend
import java.io.File
import java.security.MessageDigest

/** 열린 세션과 실제 경로, NPU 가 아니면 그 사유. */
class OpenedSession(
    val kind: ModelKind,
    val session: NativeSession,
    val backend: ComputeBackend,
    val reason: String?,
    val timings: SessionTimings,
) : AutoCloseable by session

/** 판정 과정에서 잰 시간(ms). 첫 컴파일이 아니면 compileMs = 0. */
data class SessionTimings(val compileMs: Long = 0, val loadMs: Long = 0, val selfTestMs: Long = 0)

/**
 * 세션 생성 + NPU 판정(ARCHITECTURE 2.1 r2).
 *
 * NPU 판정 = ① SoC 허용 목록(RuntimePolicy) ② QNN 세션 생성(`disable_cpu_ep_fallback=1`, 반쪽 실행 금지)
 * ③ 자가 시험 추론 코사인 ≥ 0.99. 하나라도 실패하면 같은 ONNX 를 CPU EP 로 연다.
 *
 * 컨텍스트 캐시: 생성 경로(원본 ONNX + `ep.context_enable=1`, 임시 폴더에 만든 뒤 옮김)와 로드 경로(`*_ctx.onnx` 를
 * 직접 연다, context_enable 없음)를 나눈다. 로드 실패 → 그 모델 캐시 삭제 → 생성 1회 → 실패면 CPU.
 */
class SessionFactory(
    private val env: QnnEnvironment,
    private val policy: RuntimePolicy = RuntimePolicy.DEFAULT,
    private val cpuThreads: Int = 4,
    /** 모델별 마지막 열기 요약(디버그 `state` 가 읽는다). 경로 없음. */
    private val notes: MutableMap<ModelKind, String> = java.util.concurrent.ConcurrentHashMap(),
) {
    /**
     * @param model 원본 ONNX(묶음 안, 읽기 전용).
     * @param bundleKey 묶음 식별(manifest 해시 앞부분). 캐시 키에 들어간다.
     * @param selfTest 열린 세션으로 기준 입력을 돌려 코사인을 돌려준다. null 이면 자가 시험 없이 판정(개발용).
     * @param cpuReason null 이 아니면 NPU 를 시도하지 않고 CPU 로 연다(실행 중 NPU 오류가 반복된 묶음).
     */
    fun open(kind: ModelKind, model: File, bundleKey: String, cpuReason: String? = null, selfTest: ((NativeSession) -> Double)?): OpenedSession {
        val reason = when {
            cpuReason != null -> cpuReason
            policy.preferred(env.socModel, kind.family) == ComputeBackend.CPU -> "policy:${env.socModel}"
            !env.hasHtpLibraries() -> "no libQnnHtp.so in ${env.nativeLibraryDir}"
            else -> null
        }
        if (reason == null) {
            val npu = runCatching { openNpu(kind, model, bundleKey, selfTest) }
            npu.getOrNull()?.let { return it }
            val why = npu.exceptionOrNull()?.let { "${it::class.simpleName}: ${it.message}" } ?: "unknown"
            PotoqLog.w(TAG) { "${kind.name}: NPU 실패 → CPU ($why)" }
            return openCpu(kind, model, why)
        }
        return openCpu(kind, model, reason)
    }

    fun openCpu(kind: ModelKind, model: File, reason: String?): OpenedSession {
        val t0 = System.nanoTime()
        val s = NativeSession.open(
            model.absolutePath,
            NativeSessionConfig(ep = "CPU", symbolicDims = kind.symbolicDims, threads = cpuThreads),
        )
        val loadMs = ms(t0)
        notes[kind] = "CPU load ${loadMs}ms reason=${reason ?: "-"}"
        PotoqLog.i(TAG) { "${kind.name}: CPU (load ${loadMs}ms, threads $cpuThreads, reason ${reason ?: "-"})" }
        return OpenedSession(kind, s, ComputeBackend.CPU, reason, SessionTimings(loadMs = loadMs))
    }

    private fun openNpu(kind: ModelKind, model: File, bundleKey: String, selfTest: ((NativeSession) -> Double)?): OpenedSession {
        env.prepareProcess()
        val dir = cacheDir(kind, bundleKey)
        val ctx = File(dir, "${kind.cacheName}_ctx.onnx")
        var compileMs = 0L
        if (!ctx.isFile || runCatching { tryLoad(ctx) }.onFailure { deleteCache(dir, kind) }.getOrNull()?.also { it.close() } == null) {
            val t0 = System.nanoTime()
            create(kind, model, dir)
            compileMs = ms(t0)
        }
        val t1 = System.nanoTime()
        val session = tryLoad(ctx)
        val loadMs = ms(t1)
        val t2 = System.nanoTime()
        val cos = try {
            selfTest?.invoke(session) ?: 1.0
        } catch (t: Throwable) {
            session.close()
            deleteCache(dir, kind)
            throw t
        }
        val selfMs = ms(t2)
        if (cos < SELF_TEST_MIN_COSINE) {
            session.close()
            deleteCache(dir, kind)
            error("self-test cosine $cos < $SELF_TEST_MIN_COSINE")
        }
        notes[kind] = "NPU ${if (compileMs > 0) "compiled ${compileMs}ms" else "cache"} load ${loadMs}ms cos=${"%.4f".format(cos)} ctx=${dir.name}"
        PotoqLog.i(TAG) { "${kind.name}: NPU ok (${if (compileMs > 0) "compile ${compileMs}ms, " else "cache hit, "}load ${loadMs}ms, selftest ${selfMs}ms cos=${"%.4f".format(cos)})" }
        return OpenedSession(kind, session, ComputeBackend.NPU, null, SessionTimings(compileMs, loadMs, selfMs))
    }

    private fun qnnOptions(kind: ModelKind): Map<String, String> = buildMap {
        put("backend_path", env.htpBackendPath)
        put("htp_performance_mode", "burst")
        put("htp_graph_finalization_optimization_mode", "3")
        if (kind.fp16) put("enable_htp_fp16_precision", "1")
    }

    private fun tryLoad(ctx: File): NativeSession = NativeSession.open(
        ctx.absolutePath,
        NativeSessionConfig(
            ep = "QNN",
            epOptions = qnnOptions(ModelKind.entries.first { ctx.name.startsWith(it.cacheName + "_ctx") }),
            sessionConfig = mapOf("session.disable_cpu_ep_fallback" to "1"),
            threads = 1,
        ),
    )

    /** 생성 경로: 임시 폴더에 `_ctx.onnx` + `_qnn.bin` 을 만들고 같은 이름으로 캐시 폴더에 옮긴다. */
    private fun create(kind: ModelKind, model: File, dir: File) {
        val tmp = File(env.cacheRoot, "tmp-${kind.cacheName}-${System.nanoTime()}").apply { mkdirs() }
        try {
            val tmpCtx = File(tmp, "${kind.cacheName}_ctx.onnx")
            NativeSession.open(
                model.absolutePath,
                NativeSessionConfig(
                    ep = "QNN",
                    epOptions = qnnOptions(kind),
                    sessionConfig = mapOf(
                        "session.disable_cpu_ep_fallback" to "1",
                        "ep.context_enable" to "1",
                        "ep.context_embed_mode" to "0",
                        "ep.context_file_path" to tmpCtx.absolutePath,
                    ),
                    symbolicDims = kind.symbolicDims,
                    threads = 1,
                ),
            ).close()
            check(tmpCtx.isFile) { "context model not written" }
            dir.mkdirs()
            // bin 먼저, ctx 마지막(ctx 가 있으면 완성본이라는 표지)
            tmp.listFiles().orEmpty().sortedBy { it.name.endsWith("_ctx.onnx") }.forEach { f ->
                val dst = File(dir, f.name)
                dst.delete()
                check(f.renameTo(dst)) { "rename failed: ${f.name}" }
            }
        } finally {
            tmp.deleteRecursively()
        }
    }

    fun cacheDir(kind: ModelKind, bundleKey: String): File {
        val opts = qnnOptions(kind).toSortedMap().entries.joinToString(";") +
            kind.symbolicDims.toSortedMap().entries.joinToString(";")
        val key = listOf(env.socModel, "qnn$QNN_VERSION", "ort$ORT_VERSION", bundleKey.take(12), sha(opts).take(8))
            .joinToString("-") { it.replace(Regex("[^A-Za-z0-9._]"), "_") }
        return File(env.cacheRoot, key)
    }

    private fun deleteCache(dir: File, kind: ModelKind) {
        dir.listFiles().orEmpty().filter { it.name.startsWith(kind.cacheName + "_ctx") }.forEach { it.delete() }
    }

    /** 다른 키(이전 앱·묶음 판)의 캐시 폴더를 지운다. */
    fun pruneCaches(keep: Set<File>) {
        env.cacheRoot.listFiles().orEmpty().filter { it.isDirectory && it !in keep }.forEach { it.deleteRecursively() }
    }

    private fun sha(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun ms(t0: Long) = (System.nanoTime() - t0) / 1_000_000

    companion object {
        const val TAG = "Ml"
        const val SELF_TEST_MIN_COSINE = 0.99
        const val ORT_VERSION = "1.29.0"
        const val QNN_VERSION = "2.42.0"
    }
}
