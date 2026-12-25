package app.potoq.core.ml.vector

import java.nio.ByteBuffer
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * int8 벡터 한 줄(768) + 대칭 scale. 실수 ≈ q · scale(ADR-0005). 점수 = 내적이라 노름이 그대로 점수 배율이 된다.
 *
 * 노름 불변식: 질의와 사진 첫 벡터는 단위 벡터(1). 넓은 파노라마 조각 벡터만 노름 < 1(PanoramaTiles.TILE_WEIGHT = 0.95)로
 * 저장해 점수를 낮춘다(S2-60). 저장되는 벡터는 [MIN_NORM]..[MAX_NORM] 안이어야 한다(VectorIndex.put 이 검사).
 * 그래서 저장된 벡터를 다시 정규화하면(norm 으로 나누기) 조각 가중치가 사라진다 — 하지 않는다.
 */
class QuantizedVector(val q: ByteArray, val scale: Float) {
    init {
        require(q.size == DIM) { "QuantizedVector must have $DIM values, got ${q.size}" }
    }

    companion object {
        const val DIM = 768

        /** 저장 벡터 노름 하한: 조각 가중치(0.95)보다 넉넉히 아래. 이보다 작으면 어딘가 정규화가 빠졌다. */
        const val MIN_NORM = 0.5f

        /** 저장 벡터 노름 상한: 단위 벡터 + float 오차. */
        const val MAX_NORM = 1.01f

        fun normOf(v: FloatArray): Float {
            var s = 0.0
            for (x in v) s += (x * x).toDouble()
            return sqrt(s).toFloat()
        }

        /** [v] = 단위 벡터, 또는 노름이 [MIN_NORM]..1 인 가중 벡터(클래스 설명). 노름은 scale 에 그대로 남는다. */
        fun of(v: FloatArray): QuantizedVector {
            require(v.size == DIM)
            var maxAbs = 0f
            for (x in v) maxAbs = maxOf(maxAbs, abs(x))
            val s = if (maxAbs > 0f) maxAbs / 127f else 1f
            val q = ByteArray(DIM) { i -> (v[i] / s).roundToInt().coerceIn(-127, 127).toByte() }
            return QuantizedVector(q, s)
        }
    }

    fun toFloat(): FloatArray = FloatArray(DIM) { q[it] * scale }

    fun norm(): Float {
        var s = 0.0
        for (b in q) s += (b * b).toDouble()
        return (sqrt(s) * scale).toFloat()
    }
}

/**
 * 브루트포스 top-k. [vectors] = slot×768 int8, [scales] = slot 별 float(0 = 빈 slot).
 * [allow] = 후보 slot 비트셋(null = 전부). 점수 = dot·scale_v·scale_q (코사인 근사), [minScore] 미만 제외.
 * 반환은 점수 내림차순(같으면 slot 오름차순).
 */
interface VectorKernel {
    fun topK(vectors: ByteBuffer, scales: FloatBuffer, count: Int, query: QuantizedVector, allow: LongArray?, k: Int, minScore: Float): List<Pair<Int, Float>>
}

/** 순수 Kotlin 구현(PC·단위 테스트, NEON 결과 비교 기준). */
object KotlinVectorKernel : VectorKernel {
    override fun topK(vectors: ByteBuffer, scales: FloatBuffer, count: Int, query: QuantizedVector, allow: LongArray?, k: Int, minScore: Float): List<Pair<Int, Float>> {
        val hits = ArrayList<Pair<Int, Float>>()
        val dim = QuantizedVector.DIM
        for (s in 0 until count) {
            if (allow != null) {
                val w = s ushr 6
                if (w >= allow.size || (allow[w] ushr (s and 63)) and 1L == 0L) continue
            }
            val vs = scales.get(s)
            if (vs <= 0f) continue
            var dot = 0
            val base = s * dim
            for (i in 0 until dim) dot += vectors.get(base + i) * query.q[i]
            val score = dot * vs * query.scale
            if (score >= minScore) hits += s to score
        }
        return hits.sortedWith(compareByDescending<Pair<Int, Float>> { it.second }.thenBy { it.first }).take(k)
    }
}

/**
 * NEON 구현(`libpotoq_vec.so`). [vectors]/[scales] 는 direct buffer(mmap) 여야 한다.
 * armv8.2 dotprod 가 있으면 vdotq_s32, 없으면 vmull/vpadal 경로(실행 시 HWCAP 으로 고른다, 리뷰 B1).
 */
object NativeVectorKernel : VectorKernel {
    private val loaded by lazy { System.loadLibrary("potoq_vec"); true }

    /** 이 기기에서 dotprod 경로를 쓰는가. */
    val usesDotProd: Boolean get() { check(loaded); return nativeHasDotProd() }

    /** 시험용: 같은 두 벡터를 dotprod/NEON 경로로 따로 내적. */
    fun dot(a: ByteArray, b: ByteArray, dotprod: Boolean): Int { check(loaded); return nativeDot(a, b, dotprod) }

    override fun topK(vectors: ByteBuffer, scales: FloatBuffer, count: Int, query: QuantizedVector, allow: LongArray?, k: Int, minScore: Float): List<Pair<Int, Float>> {
        check(loaded)
        require(vectors.isDirect && scales.isDirect) { "direct buffers required" }
        val slots = IntArray(k)
        val scores = FloatArray(k)
        val n = nativeTopK(vectors, scales, count, query.q, query.scale, allow, k, minScore, slots, scores)
        check(n >= 0) { "nativeTopK failed" }
        return List(n) { slots[it] to scores[it] }
    }

    @JvmStatic private external fun nativeHasDotProd(): Boolean

    @JvmStatic private external fun nativeDot(a: ByteArray, b: ByteArray, dotprod: Boolean): Int

    @JvmStatic private external fun nativeTopK(
        vectors: ByteBuffer, scales: FloatBuffer, count: Int, query: ByteArray, queryScale: Float,
        allow: LongArray?, k: Int, minScore: Float, outSlots: IntArray, outScores: FloatArray,
    ): Int
}
