package app.potoq.core.index.vector

import app.potoq.core.database.index.IndexDao
import app.potoq.core.database.index.VectorSlotEntity
import app.potoq.core.ml.util.Vectors
import app.potoq.core.ml.vector.KotlinVectorKernel
import app.potoq.core.ml.vector.QuantizedVector
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.lang.reflect.Proxy
import java.nio.file.Files
import kotlin.random.Random

/**
 * 0.9.2: 분석 제외 폴더 사진의 벡터는 지우지 않고 남는다. 말로 찾기·비슷한 사진은 허용 집합(보이고 제외 폴더가 아닌 사진)을
 * 넘기고, 색인은 그 집합으로 비트셋을 만들어 **순위를 매기기 전에** 거른다. 그래서 질의에 가장 가까운 사진 대부분이 숨겨져 있어도
 * 상위 K 는 보이는 사진 K 장으로 찬다(나중에 거르면 K 보다 적게 남는다).
 */
class VectorIndexAllowTest {
    private fun unit(seed: Int) = Random(seed).let { r -> Vectors.l2Normalize(FloatArray(768) { r.nextFloat() - 0.5f }) }

    /** [base] 쪽으로 [t] 만큼 당긴 단위 벡터(클수록 질의에 가깝다). */
    private fun near(base: FloatArray, seed: Int, t: Float): FloatArray {
        val n = unit(seed)
        return Vectors.l2Normalize(FloatArray(768) { base[it] * t + n[it] * (1 - t) })
    }

    @Test fun topKFillsWithVisibleWhenMostNearestAreHidden() = runBlocking<Unit> {
        val dir = Files.createTempDirectory("vec").toFile()
        val query = unit(1)
        // 사진 1..40: 1..30 은 제외 폴더(질의에 아주 가깝다), 31..40 은 보이는 사진(덜 가깝다).
        val vectors = (1L..40L).associateWith { id -> near(query, id.toInt() + 100, if (id <= 30) 0.9f else 0.4f) }
        val rows = ArrayList<VectorSlotEntity>()
        VectorStore(dir, KotlinVectorKernel).use { s ->
            s.reconcile(emptySet())
            vectors.forEach { (id, v) ->
                val slot = s.allocate()
                s.put(slot, QuantizedVector.of(v))
                rows += VectorSlotEntity(slot, id, 0, IndexDao.BACKEND_CPU)
            }
            s.flush()
        }
        val dao = Proxy.newProxyInstance(IndexDao::class.java.classLoader, arrayOf(IndexDao::class.java)) { _, m, _ ->
            when (m.name) {
                "allSlots" -> rows
                else -> error("unexpected ${m.name}")
            }
        } as IndexDao
        val index = VectorIndex(dir, dao, KotlinVectorKernel)

        val visible = (31L..40L).toList()
        val hits = index.search(query, visible, k = 5)
        assertThat(hits).hasSize(5)
        assertThat(hits.map { it.mediaId }).containsNoneIn(1L..30L)
        assertThat(visible).containsAtLeastElementsIn(hits.map { it.mediaId })

        // 다시 켜면(허용 집합에 다시 들면) 남아 있던 벡터로 바로 맨 앞에 온다(다시 계산 없음).
        val all = index.search(query, (1L..40L).toList(), k = 5)
        assertThat(all.map { it.mediaId }.all { it <= 30 }).isTrue()
        dir.deleteRecursively()
    }
}
