package app.potoq.core.index.vector

import android.content.Context
import app.potoq.core.database.index.IndexDao
import app.potoq.core.database.index.VectorSlotEntity
import app.potoq.core.ml.vector.QuantizedVector
import app.potoq.core.ml.vector.VectorKernel
import app.potoq.core.model.ComputeBackend
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 검색 결과 하나: 사진 id 와 코사인(동영상은 장면 중 최댓값). */
data class VectorHit(val mediaId: Long, val cosine: Float)

/**
 * 사진 벡터 색인(ADR-0005): [VectorStore](파일) + `vector_slot`(DB, slot ↔ 사진·장면 진실).
 *
 * - 쓰기 순서: 벡터 쓰기 → flush → DB 커밋 → 옛 slot 해제. 앱이 죽어도 DB 가 가리키는 벡터는 완성본.
 * - DB 의 CASCADE(사진 행 삭제)로 사라진 slot 은 열 때 [VectorStore.reconcile] 이 빈칸으로 돌린다(코어 B 리뷰).
 * - 휴지통 사진의 slot 은 지우지 않는다. 검색 때 호출 쪽이 넘기는 허용 집합(보이는 사진)으로 거른다(ARCHITECTURE 11.2).
 */
@Singleton
class VectorIndex(
    private val dir: File,
    private val dao: IndexDao,
    kernel: VectorKernel,
) {
    @Inject constructor(@ApplicationContext context: Context, dao: IndexDao, kernel: VectorKernel) :
        this(File(context.noBackupFilesDir, "index"), dao, kernel)

    private val store = VectorStore(dir, kernel)
    private val lock = Mutex()
    private var opened = false

    /** slot → media id(-1 = 빈칸). 검색 결과를 사진으로 바꾸고 허용 비트셋을 만든다. */
    @Volatile private var slotMedia = LongArray(0)
    private val mediaSlots = HashMap<Long, IntArray>()

    private suspend fun <T> locked(block: suspend () -> T): T = lock.withLock {
        withContext(Dispatchers.IO) {
            if (!opened) openLocked()
            block()
        }
    }

    private suspend fun openLocked() {
        val rows = dao.allSlots()
        store.reconcile(rows.mapTo(HashSet()) { it.slot })
        mediaSlots.clear()
        val sm = LongArray(store.count) { -1L }
        for (r in rows) {
            sm[r.slot] = r.mediaId
            mediaSlots[r.mediaId] = (mediaSlots[r.mediaId] ?: IntArray(0)) + r.slot
        }
        slotMedia = sm
        opened = true
    }

    /**
     * 사진 한 장의 벡터를 바꿔 넣는다. [vectors] 768차원: 첫 벡터 = 사진 전체(단위 벡터, 비슷한 사진·분류·정리 묶음이 쓴다),
     * 그 뒤 = 동영상 장면(단위) 또는 넓은 파노라마 조각(노름 0.95, S2-60). 검색은 사진의 모든 벡터 중 최댓값이라
     * 조각 하나가 맞은 파노라마가 0.95×코사인으로 섞일 수 있다(일반 사진의 "비슷한 사진" 포함). 노름 범위는 [QuantizedVector] 설명.
     */
    suspend fun put(mediaId: Long, vectors: List<FloatArray>, backend: ComputeBackend) = locked {
        require(vectors.isNotEmpty())
        for (v in vectors) {
            val n = QuantizedVector.normOf(v)
            require(n in QuantizedVector.MIN_NORM..QuantizedVector.MAX_NORM) { "vector norm $n outside ${QuantizedVector.MIN_NORM}..${QuantizedVector.MAX_NORM}" }
        }
        val old = mediaSlots[mediaId] ?: IntArray(0)
        val slots = IntArray(vectors.size) { store.allocate() }
        vectors.forEachIndexed { i, v -> store.put(slots[i], QuantizedVector.of(v)) }
        store.flush()
        dao.replaceSlots(
            mediaId,
            slots.mapIndexed { i, s -> VectorSlotEntity(s, mediaId, i, if (backend == ComputeBackend.NPU) IndexDao.BACKEND_NPU else IndexDao.BACKEND_CPU) },
        )
        old.forEach { store.release(it) }
        val sm = if (store.count > slotMedia.size) slotMedia.copyOf(store.count).also { it.fill(-1L, slotMedia.size) } else slotMedia
        old.forEach { sm[it] = -1L }
        slots.forEach { sm[it] = mediaId }
        slotMedia = sm
        mediaSlots[mediaId] = slots
    }

    suspend fun forget(mediaIds: Collection<Long>) = locked {
        if (mediaIds.isEmpty()) return@locked
        mediaIds.chunked(900).forEach { dao.deleteSlotsOf(it) }
        val sm = slotMedia
        for (id in mediaIds) mediaSlots.remove(id)?.forEach { s ->
            store.release(s)
            if (s < sm.size) sm[s] = -1L
        }
    }

    /** 저장된 벡터(장면 순서). 없으면 빈 목록. */
    suspend fun vectors(mediaId: Long): List<FloatArray> = locked {
        val slots = mediaSlots[mediaId] ?: IntArray(0)
        slots.toList().mapNotNull { s -> store.get(s)?.toFloat() }
    }

    suspend fun has(mediaId: Long): Boolean = locked { mediaSlots.containsKey(mediaId) }

    /**
     * [query] 와 가까운 사진. [allow] = 후보 사진 id(보이는 사진·조건). 장면이 여럿이면 최댓값.
     * [k] 는 사진 수 기준(장면 중복을 감안해 넉넉히 뽑은 뒤 합친다).
     */
    suspend fun search(query: FloatArray, allow: Collection<Long>, k: Int, minCosine: Float = -1f): List<VectorHit> =
        searchMany(listOf(query), allow, k, minCosine).single()

    /** 여러 질의를 같은 [allow] 로(비트셋은 한 번만 만든다, 리뷰 M8). 결과는 질의 순서. */
    suspend fun searchMany(queries: List<FloatArray>, allow: Collection<Long>, k: Int, minCosine: Float = -1f): List<List<VectorHit>> = locked {
        if (queries.isEmpty()) return@locked emptyList()
        if (allow.isEmpty()) return@locked queries.map { emptyList() }
        val sm = slotMedia
        val bits = LongArray((sm.size + 63) / 64)
        var any = false
        for (id in allow) mediaSlots[id]?.forEach { s -> bits[s ushr 6] = bits[s ushr 6] or (1L shl (s and 63)); any = true }
        if (!any) return@locked queries.map { emptyList() }
        queries.map { q -> merge(sm, store.search(QuantizedVector.of(q), bits, k * 3, minCosine), k) }
    }

    private fun merge(sm: LongArray, raw: List<Pair<Int, Float>>, k: Int): List<VectorHit> {
        val best = LinkedHashMap<Long, Float>()
        for ((slot, score) in raw) {
            val id = sm.getOrElse(slot) { -1L }
            if (id < 0) continue
            if (score > (best[id] ?: -2f)) best[id] = score
        }
        return best.entries.sortedByDescending { it.value }.take(k).map { VectorHit(it.key, it.value) }
    }

    /** 사진들의 벡터(장면 평균 아님: 첫 장면 = 대표). 묶음 계산용. */
    suspend fun firstVectors(mediaIds: Collection<Long>): Map<Long, FloatArray> = locked {
        mediaIds.mapNotNull { id -> mediaSlots[id]?.firstOrNull()?.let { store.get(it) }?.let { id to it.toFloat() } }.toMap()
    }

    suspend fun embeddedIds(): Set<Long> = locked { HashSet(mediaSlots.keys) }

    suspend fun clear() = locked {
        store.clear()
        mediaSlots.clear()
        slotMedia = LongArray(0)
        opened = false
    }
}
