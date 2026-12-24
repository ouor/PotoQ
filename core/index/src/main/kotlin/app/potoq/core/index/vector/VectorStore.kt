package app.potoq.core.index.vector

import app.potoq.core.ml.vector.QuantizedVector
import app.potoq.core.ml.vector.VectorKernel
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * 벡터 파일(ADR-0005): `vectors.i8`(slot × 768 int8) + `vectors.scale`(slot 별 float32, 0 = 빈 slot).
 * 두 파일을 용량 단위([GROW] slot)로 늘려 READ_WRITE mmap 한다. 검색은 매핑 위에서 [kernel] 한 번.
 *
 * slot ↔ 사진 연결은 DB `vector_slot`(호출 쪽 [VectorIndex])이 진실이다. 열 때 [reconcile] 로 DB 에 없는 slot 을 비운다.
 * 쓰기 순서: 벡터 쓰기 → [flush] → DB 커밋(앱이 죽어도 DB 가 가리키는 벡터는 항상 완성본).
 * 스레드: 쓰기는 이 객체 잠금, 검색은 잠금 없이(매핑은 늘기만 하고 기존 slot 내용은 원자적 float 쓰기로 바뀐다).
 */
class VectorStore(private val dir: File, private val kernel: VectorKernel) : AutoCloseable {
    private val dim = QuantizedVector.DIM
    private var vecFile: RandomAccessFile? = null
    private var scaleFile: RandomAccessFile? = null
    @Volatile private var vec: MappedByteBuffer? = null
    @Volatile private var scales: FloatBuffer? = null
    @Volatile private var capacity = 0

    /** 쓰인 slot 의 끝(검색 범위). */
    @Volatile var count = 0
        private set
    private val free = java.util.TreeSet<Int>()

    @Synchronized
    fun open() {
        if (vecFile != null) return
        dir.mkdirs()
        vecFile = RandomAccessFile(File(dir, "vectors.i8"), "rw")
        scaleFile = RandomAccessFile(File(dir, "vectors.scale"), "rw")
        val cap = (scaleFile!!.length() / 4).toInt()
        map(maxOf(cap, GROW))
    }

    /** DB 에 기록된 slot 집합으로 맞춘다: 그 밖의 slot 은 비우고 빈칸 목록을 만든다. */
    @Synchronized
    fun reconcile(used: Set<Int>) {
        open()
        val max = used.maxOrNull() ?: -1
        if (max >= capacity) map(roundUp(max + 1))
        count = max + 1
        free.clear()
        val s = scales!!
        for (i in 0 until capacity) {
            if (i in used) continue
            if (s.get(i) != 0f) s.put(i, 0f)
            if (i < count) free += i
        }
    }

    @Synchronized
    fun allocate(): Int {
        free.pollFirst()?.let { return it }
        val slot = count
        if (slot >= capacity) map(roundUp(slot + 1))
        count = slot + 1
        return slot
    }

    @Synchronized
    fun put(slot: Int, v: QuantizedVector) {
        require(slot in 0 until count)
        val b = vec!!
        val base = slot * dim
        for (i in 0 until dim) b.put(base + i, v.q[i])
        scales!!.put(slot, v.scale)
    }

    @Synchronized
    fun release(slot: Int) {
        if (slot !in 0 until count) return
        scales!!.put(slot, 0f)
        free += slot
    }

    fun get(slot: Int): QuantizedVector? {
        val s = scales ?: return null
        if (slot !in 0 until count) return null
        val sc = s.get(slot)
        if (sc <= 0f) return null
        val b = vec!!
        val base = slot * dim
        return QuantizedVector(ByteArray(dim) { b.get(base + it) }, sc)
    }

    /** 빈칸 비율(압축 판단: 20% 초과면 다시 쓰기 — 아직 미구현, 빈칸은 재사용된다). */
    val freeRatio: Float get() = if (count == 0) 0f else free.size.toFloat() / count

    fun search(query: QuantizedVector, allow: LongArray?, k: Int, minScore: Float): List<Pair<Int, Float>> {
        val v = vec ?: return emptyList()
        val s = scales ?: return emptyList()
        return kernel.topK(v, s, count, query, allow, k, minScore)
    }

    @Synchronized
    fun flush() {
        vec?.force()
        (scaleBuffer)?.force()
    }

    private var scaleBuffer: MappedByteBuffer? = null

    private fun map(cap: Int) {
        val vf = vecFile!!.channel
        val sf = scaleFile!!.channel
        if (vecFile!!.length() < cap.toLong() * dim) vecFile!!.setLength(cap.toLong() * dim)
        if (scaleFile!!.length() < cap * 4L) scaleFile!!.setLength(cap * 4L)
        vec = vf.map(FileChannel.MapMode.READ_WRITE, 0, cap.toLong() * dim)
        val sb = sf.map(FileChannel.MapMode.READ_WRITE, 0, cap * 4L).order(ByteOrder.LITTLE_ENDIAN) as MappedByteBuffer
        scaleBuffer = sb
        scales = sb.asFloatBuffer()
        capacity = cap
    }

    private fun roundUp(n: Int) = ((n + GROW - 1) / GROW) * GROW

    /** 분석 데이터 지우기: 파일을 비운다. */
    @Synchronized
    fun clear() {
        close()
        File(dir, "vectors.i8").delete()
        File(dir, "vectors.scale").delete()
        count = 0
        free.clear()
    }

    @Synchronized
    override fun close() {
        flush()
        vec = null
        scales = null
        scaleBuffer = null
        vecFile?.close()
        scaleFile?.close()
        vecFile = null
        scaleFile = null
    }

    companion object {
        const val GROW = 4096
    }
}
