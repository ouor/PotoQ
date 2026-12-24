package app.potoq.core.ml.siglip

import app.potoq.core.common.modelfiles.TextEmbedQuant
import app.potoq.core.ml.runtime.OpenedSession
import app.potoq.core.ml.runtime.TensorInput
import app.potoq.core.ml.runtime.TensorType
import app.potoq.core.ml.runtime.directBuffer
import app.potoq.core.ml.tokenizer.SiglipTokenizer
import app.potoq.core.model.ComputeBackend
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * SigLIP2 텍스트 인코더(ARCHITECTURE 2.2): 토크나이즈 → int8 표 행(mmap) × 행 scale → 텐서 단위 uint16 재양자화
 * → `embedding_q` [1,64,768] → 본체 세션 → L2 정규화 768차원. tools/model-bundle prep.embedding_q_from_i8 과 같은 식.
 * 스레드 안전하지 않다: NPU 스레드에서만 부른다.
 */
class TextEncoder internal constructor(
    private val session: OpenedSession,
    private val tokenizer: SiglipTokenizer,
    private val table: TokenTable,
    private val quant: TextEmbedQuant,
) : AutoCloseable {
    val backend: ComputeBackend get() = session.backend

    private val input = TensorInput.allocate(TensorType.UINT16, 1, SiglipSpec.TOKENS.toLong(), SiglipSpec.DIM.toLong())
    private val out = directBuffer(SiglipSpec.DIM * 2)
    private val embedding = ShortArray(SiglipSpec.TOKENS * SiglipSpec.DIM)
    private val row = ByteArray(SiglipSpec.DIM)

    fun embed(text: String, runConfig: Map<String, String> = emptyMap()): FloatArray {
        val ids = tokenizer.encode(text).ids
        fillEmbedding(ids, table, quant, embedding, row)
        input.buffer.asShortBuffer().put(embedding)
        session.session.run(listOf(input), out, runConfig)
        return SiglipSpec.TEXT_OUT.dequantizeNormalized(out.asShortBuffer())
    }

    override fun close() {
        session.close()
        tokenizer.close()
    }

    /** 토큰 표: `token_embed_i8.bin`(VOCAB×768 int8, mmap) + `token_embed_i8_scale.f32`(행별 scale). */
    class TokenTable(val rows: MappedByteBuffer, val scales: FloatArray) {
        companion object {
            fun open(i8: File, scale: File): TokenTable {
                val rows = RandomAccessFile(i8, "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) }
                require(rows.capacity().toLong() == SiglipSpec.VOCAB.toLong() * SiglipSpec.DIM) { "token table size ${rows.capacity()}" }
                val sb = java.nio.ByteBuffer.wrap(scale.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                require(sb.remaining() == SiglipSpec.VOCAB) { "scale size ${sb.remaining()}" }
                return TokenTable(rows, FloatArray(SiglipSpec.VOCAB).also { sb.get(it) })
            }
        }
    }

    companion object {
        /** float32 연산 순서까지 numpy 와 같게: real = i8·scale, q = rint(real / u16Scale) + zp, 0..65535 로 자름. */
        internal fun fillEmbedding(ids: IntArray, table: TokenTable, quant: TextEmbedQuant, dst: ShortArray, row: ByteArray) {
            val u16Scale = quant.u16Scale.toFloat()
            val zp = quant.u16ZeroPoint
            val dim = SiglipSpec.DIM
            val rows = table.rows.duplicate()
            for (t in 0 until SiglipSpec.TOKENS) {
                val id = ids[t]
                val s = table.scales[id]
                rows.position(id * dim)
                rows.get(row)
                val base = t * dim
                for (d in 0 until dim) {
                    val real = row[d] * s
                    val q = Math.rint((real / u16Scale).toDouble()).toInt() + zp
                    dst[base + d] = q.coerceIn(0, 65535).toShort()
                }
            }
        }
    }
}
