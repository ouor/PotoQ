package app.potoq.core.index.classify

import app.potoq.core.index.rank.RankingConfig
import app.potoq.core.ml.runtime.ModelRuntime
import app.potoq.core.ml.util.Vectors
import app.potoq.core.model.Category
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 프롬프트 벡터(묶음별 평균 정규화). 묶음이 바뀌면 다시 만든다. */
class PromptVectors(val textness: List<FloatArray>, val category: Map<Category, FloatArray>) {
    /** 글자성 = 프롬프트별 SigLIP 확률 중 최댓값(재현율 우선). */
    fun textScore(image: FloatArray, cfg: RankingConfig): Float = textness.maxOf { cfg.probability(Vectors.dot(image, it)) }

    fun categoryProbs(image: FloatArray, cfg: RankingConfig): Map<Category, Float> =
        category.mapValues { (_, v) -> cfg.probability(Vectors.dot(image, v)) }
}

/**
 * [Prompts] 를 텍스트 인코더로 한 번 인코딩해 메모리에 둔다(프롬프트 20여 개 × 3 ms).
 * ARCHITECTURE 2.5 의 `index/prompt_vectors.bin` 파일 캐시는 두지 않는다: 텍스트 세션은 검색 때도 열려 있어 다시 만드는 비용이 작다.
 */
@Singleton
class PromptBank @Inject constructor(private val runtime: ModelRuntime) {
    private val lock = Mutex()
    private var key: String? = null
    private var cached: PromptVectors? = null

    suspend fun get(): PromptVectors? = lock.withLock {
        val id = runtime.bundleId ?: return@withLock null
        cached?.takeIf { key == id }?.let { return@withLock it }
        val text = runtime.text() ?: return@withLock null
        val v = runtime.run { Prompts.ALL.associateWith { text.embed(it) } }
        PromptVectors(
            textness = Prompts.TEXTNESS.map { v.getValue(it) },
            category = Prompts.CATEGORY.mapValues { (_, ps) -> Vectors.meanNormalized(ps.map { v.getValue(it) }) },
        ).also {
            cached = it
            key = id
        }
    }
}
