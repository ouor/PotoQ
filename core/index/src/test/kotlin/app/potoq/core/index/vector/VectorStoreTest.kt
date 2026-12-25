package app.potoq.core.index.vector

import app.potoq.core.ml.util.Vectors
import app.potoq.core.ml.vector.KotlinVectorKernel
import app.potoq.core.ml.vector.QuantizedVector
import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import kotlin.random.Random
import org.junit.Test

class VectorStoreTest {
    private fun unit(seed: Int) = Vectors.l2Normalize(FloatArray(768) { Random(seed).let { r -> List(768) { r.nextFloat() - 0.5f } }[it] })

    @Test fun putSearchReleaseReopen() {
        val dir = Files.createTempDirectory("vec").toFile()
        val vs = List(10) { unit(it) }
        VectorStore(dir, KotlinVectorKernel).use { s ->
            s.reconcile(emptySet())
            vs.forEach { v -> s.put(s.allocate(), QuantizedVector.of(v)) }
            val hits = s.search(QuantizedVector.of(vs[3]), null, 3, -1f)
            assertThat(hits.first().first).isEqualTo(3)
            assertThat(hits.first().second).isWithin(0.01f).of(1f)
            s.release(3)
            assertThat(s.search(QuantizedVector.of(vs[3]), null, 1, -1f).first().first).isNotEqualTo(3)
            assertThat(s.allocate()).isEqualTo(3) // 빈칸 재사용
            s.flush()
        }
        VectorStore(dir, KotlinVectorKernel).use { s ->
            s.reconcile(setOf(0, 1, 2))
            assertThat(s.count).isEqualTo(3)
            assertThat(s.get(5)).isNull()
            val allow = LongArray(1) { 1L shl 1 }
            assertThat(s.search(QuantizedVector.of(vs[0]), allow, 5, -1f).map { it.first }).containsExactly(1)
        }
        dir.deleteRecursively()
    }

    /** 노름 불변식(QuantizedVector 설명): 0.95 로 줄인 조각 벡터는 저장 뒤에도 점수가 0.95 배다(다시 정규화되지 않는다). */
    @Test fun weightedVectorKeepsItsNormThroughTheStore() {
        val dir = Files.createTempDirectory("vec").toFile()
        val v = unit(7)
        val tile = FloatArray(768) { v[it] * 0.95f }
        assertThat(QuantizedVector.normOf(tile)).isWithin(1e-4f).of(0.95f)
        assertThat(QuantizedVector.normOf(tile)).isAtLeast(QuantizedVector.MIN_NORM)
        assertThat(QuantizedVector.normOf(v)).isAtMost(QuantizedVector.MAX_NORM)
        VectorStore(dir, KotlinVectorKernel).use { s ->
            s.reconcile(emptySet())
            val slot = s.allocate()
            s.put(slot, QuantizedVector.of(tile))
            assertThat(s.get(slot)!!.norm()).isWithin(0.01f).of(0.95f)
            assertThat(s.search(QuantizedVector.of(v), null, 1, -1f).single().second).isWithin(0.01f).of(0.95f)
        }
        dir.deleteRecursively()
    }
}
