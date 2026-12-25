package app.potoq.core.index.classify

import android.content.Context
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.index.rank.RankingConfig
import app.potoq.core.ml.api.HtpPerfMode
import app.potoq.core.ml.api.ModelStatus
import app.potoq.core.ml.api.Priority
import app.potoq.core.ml.api.TextEmbedder
import app.potoq.core.ml.util.Vectors
import app.potoq.core.model.Category
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 프롬프트 벡터(묶음별 평균 정규화). 묶음이 바뀌면 다시 만든다. */
class PromptVectors(val textness: List<FloatArray>, val category: Map<Category, FloatArray>) {
    /** 글자성 = 프롬프트별 SigLIP 확률 중 최댓값(재현율 우선). */
    fun textScore(image: FloatArray, cfg: RankingConfig): Float = textness.maxOf { cfg.probability(Vectors.dot(image, it)) }

    fun categoryProbs(image: FloatArray, cfg: RankingConfig): Map<Category, Float> =
        category.mapValues { (_, v) -> cfg.probability(Vectors.dot(image, v)) }
}

/**
 * [Prompts] 의 텍스트 벡터. 메모리 → 파일(`noBackupFilesDir/index/prompt_vectors.bin`, ARCHITECTURE 2.5) → 텍스트 인코더 순.
 * 파일이 있으면 분석만 도는 동안 텍스트 세션을 열지 않는다. 열쇠 = 모델 묶음 id + [Prompts.VERSION] + 프롬프트 목록.
 */
@Singleton
class PromptBank(private val model: ModelStatus, private val embedder: TextEmbedder, private val file: File?) {
    @Inject constructor(@ApplicationContext context: Context, model: ModelStatus, embedder: TextEmbedder) :
        this(model, embedder, File(File(context.noBackupFilesDir, "index"), FILE_NAME))

    private val lock = Mutex()
    private var key: String? = null
    private var cached: PromptVectors? = null

    suspend fun get(): PromptVectors? = lock.withLock {
        val id = model.bundleKey ?: return@withLock null
        val want = "$id|${Prompts.VERSION}"
        cached?.takeIf { key == want }?.let { return@withLock it }
        val t0 = System.nanoTime()
        val fromFile = withContext(Dispatchers.IO) { file?.let { read(it, want) } }
        val raw = fromFile ?: encode()?.also { v ->
            file?.let { f -> withContext(Dispatchers.IO) { runCatching { write(f, want, v) }.onFailure { PotoqLog.w(TAG, it) { "prompt cache write failed" } } } }
        } ?: return@withLock null.also { PotoqLog.w(TAG) { "prompt vectors unavailable (text model not ready)" } }
        PotoqLog.i(TAG) { "prompt vectors ${if (fromFile != null) "cache" else "encoded"} n=${raw.size} ${(System.nanoTime() - t0) / 1_000_000}ms v=${Prompts.VERSION}" }
        build(raw).also {
            cached = it
            key = want
        }
    }

    private suspend fun encode(): Map<String, FloatArray>? {
        val out = LinkedHashMap<String, FloatArray>()
        for (p in Prompts.ALL) out[p] = embedder.embedText(p, HtpPerfMode.HIGH_PERFORMANCE, Priority.ANALYSIS) ?: return null
        return out
    }

    private fun build(v: Map<String, FloatArray>) = PromptVectors(
        textness = Prompts.TEXTNESS.map { v.getValue(it) },
        category = Prompts.CATEGORY.mapValues { (_, ps) -> Vectors.meanNormalized(ps.map { v.getValue(it) }) },
    )

    companion object {
        private const val TAG = "Ml"
        const val FILE_NAME = "prompt_vectors.bin"
        private const val MAGIC = 0x50565431 // "PVT1"

        /** 열쇠가 다르거나 프롬프트 목록이 다르거나 깨졌으면 null. */
        internal fun read(f: File, key: String): Map<String, FloatArray>? = runCatching {
            if (!f.isFile) return null
            DataInputStream(f.inputStream().buffered()).use { inp ->
                if (inp.readInt() != MAGIC || inp.readUTF() != key) return null
                val dim = inp.readInt()
                val n = inp.readInt()
                val out = LinkedHashMap<String, FloatArray>(n)
                repeat(n) {
                    val p = inp.readUTF()
                    out[p] = FloatArray(dim) { inp.readFloat() }
                }
                out.takeIf { it.keys == Prompts.ALL.toSet() }
            }
        }.getOrNull()

        /** 임시 파일에 쓰고 바꿔 단다. */
        internal fun write(f: File, key: String, v: Map<String, FloatArray>) {
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, "${f.name}.tmp")
            DataOutputStream(tmp.outputStream().buffered()).use { out ->
                out.writeInt(MAGIC)
                out.writeUTF(key)
                out.writeInt(v.values.first().size)
                out.writeInt(v.size)
                for ((p, vec) in v) {
                    out.writeUTF(p)
                    vec.forEach(out::writeFloat)
                }
            }
            if (!tmp.renameTo(f)) {
                f.delete()
                check(tmp.renameTo(f)) { "rename failed" }
            }
        }
    }
}
