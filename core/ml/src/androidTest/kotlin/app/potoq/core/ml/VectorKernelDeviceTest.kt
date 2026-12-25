package app.potoq.core.ml

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.potoq.core.ml.util.Vectors
import app.potoq.core.ml.vector.KotlinVectorKernel
import app.potoq.core.ml.vector.NativeVectorKernel
import app.potoq.core.ml.vector.QuantizedVector
import com.google.common.truth.Truth.assertThat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random
import org.junit.Test
import org.junit.runner.RunWith

/** 리뷰 B1: dotprod 경로와 NEON 대체 경로가 순수 Kotlin 과 같은 값을 내는지(극단값 포함). */
@RunWith(AndroidJUnit4::class)
class VectorKernelDeviceTest {
    private val dim = QuantizedVector.DIM

    @Test fun bothNativePathsMatchKotlin() {
        measure("vec.usesDotProd", NativeVectorKernel.usesDotProd)
        val r = Random(3)
        val cases = List(50) { ByteArray(dim) { r.nextInt(-128, 128).toByte() } to ByteArray(dim) { r.nextInt(-128, 128).toByte() } } +
            listOf(ByteArray(dim) { -128 } to ByteArray(dim) { -128 }, ByteArray(dim) { 127 } to ByteArray(dim) { -128 })
        for ((a, b) in cases) {
            var want = 0
            for (i in 0 until dim) want += a[i] * b[i]
            assertThat(NativeVectorKernel.dot(a, b, dotprod = false)).isEqualTo(want)
            assertThat(NativeVectorKernel.dot(a, b, dotprod = true)).isEqualTo(want)
        }
    }

    @Test fun topKMatchesKotlinAndRejectsShortBuffers() {
        val r = Random(5)
        val n = 300
        val vecs = ByteBuffer.allocateDirect(n * dim).order(ByteOrder.LITTLE_ENDIAN)
        val scales = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        repeat(n) { s ->
            val v = QuantizedVector.of(Vectors.l2Normalize(FloatArray(dim) { r.nextFloat() - 0.5f }))
            vecs.put(v.q)
            scales.put(s, if (s % 17 == 0) 0f else v.scale)
        }
        vecs.rewind()
        val q = QuantizedVector.of(Vectors.l2Normalize(FloatArray(dim) { r.nextFloat() - 0.5f }))
        val allow = LongArray((n + 63) / 64) { -1L }.also { it[1] = 0L }
        val native = NativeVectorKernel.topK(vecs, scales, n, q, allow, 20, -1f)
        val kotlin = KotlinVectorKernel.topK(vecs, scales, n, q, allow, 20, -1f)
        assertThat(native.map { it.first }).isEqualTo(kotlin.map { it.first })
        assertThat(runCatching { NativeVectorKernel.topK(vecs, scales, n + 1, q, null, 5, -1f) }.isFailure).isTrue()
    }
}
