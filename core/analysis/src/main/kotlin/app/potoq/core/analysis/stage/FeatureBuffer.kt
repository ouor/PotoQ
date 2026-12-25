package app.potoq.core.analysis.stage

import app.potoq.core.database.index.CategoryValues
import app.potoq.core.database.index.IndexDao
import app.potoq.core.database.index.QualityValues
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 품질·분류 값(media_features)을 배치 끝에 한 트랜잭션으로 쓴다(변경 알림이 사진마다가 아니라 배치마다 한 번).
 * 엔진이 배치 끝([flush], AnalysisStage.endBatch)을 부르기 전까지는 값마다 바로 쓴다.
 * 같은 배치 안에서 뒤 단계(OCR 대상 판정)가 글자성을 읽으면 아직 안 쓴 값을 [textScore] 로 먼저 본다.
 */
@Singleton
class FeatureBuffer @Inject constructor(private val dao: IndexDao) {
    private val quality = LinkedHashMap<Long, QualityValues>()
    private val categories = LinkedHashMap<Long, CategoryValues>()

    /** 엔진이 배치 끝을 알려 주는가(첫 endBatch 뒤 true). */
    @Volatile private var batched = false

    suspend fun put(q: QualityValues) {
        synchronized(this) { quality[q.mediaId] = q }
        if (!batched) flush()
    }

    suspend fun put(c: CategoryValues) {
        synchronized(this) { categories[c.mediaId] = c }
        if (!batched) flush()
    }

    /** 아직 안 쓴 글자성. 버퍼에 없으면 [Unknown]. */
    @Synchronized fun textScore(mediaId: Long): Any? = if (quality.containsKey(mediaId)) quality.getValue(mediaId).textScore else Unknown

    @Synchronized fun drop(ids: Collection<Long>) {
        ids.forEach { quality.remove(it); categories.remove(it) }
    }

    /** 배치 끝. 실패하면 값을 되돌려 놓고 던진다(엔진은 장부를 기록하지 않아 배치가 다시 돈다). */
    suspend fun endBatch() {
        batched = true
        flush()
    }

    private suspend fun flush() {
        val (q, c) = synchronized(this) {
            (quality.values.toList() to categories.values.toList()).also { quality.clear(); categories.clear() }
        }
        if (q.isEmpty() && c.isEmpty()) return
        try {
            dao.applyFeatures(q, c)
        } catch (e: Throwable) {
            synchronized(this) {
                q.forEach { quality.putIfAbsent(it.mediaId, it) }
                c.forEach { categories.putIfAbsent(it.mediaId, it) }
            }
            throw e
        }
    }

    object Unknown
}
