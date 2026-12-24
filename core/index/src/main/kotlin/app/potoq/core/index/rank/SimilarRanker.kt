package app.potoq.core.index.rank

import app.potoq.core.index.quality.ImageQuality
import kotlin.math.abs

/** 비슷한 사진 후보 한 장(브루트포스 결과 + media·features). */
data class SimilarCandidate(
    val mediaId: Long,
    val cosine: Float,
    val dayKey: Int,
    val sortKey: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val dHash: Long?,
)

data class SimilarBasis(val dayKey: Int?, val width: Int, val height: Int, val sizeBytes: Long, val dHash: Long?)

data class SimilarSplit(
    val originals: List<Pair<SimilarCandidate, Pair<Float, Float>>>,
    val sameDay: List<SimilarCandidate>,
    val otherDays: List<Pair<Int, List<SimilarCandidate>>>,
)

/**
 * 비슷한 사진(R-01~R-03, ARCHITECTURE 2.5). 상수는 QA(Hit@1 95%)로 조정한다.
 * - [minCosine] 미만은 버린다.
 * - 원본 후보: cos ≥ [originalCosine], dHash 해밍 ≤ [originalHamming], 가로세로비 차 < [aspectTolerance],
 *   화소 수 또는 용량이 기준보다 크다. (화소비, 용량비)를 함께 돌려준다.
 * - 나머지: 기준과 같은 날 / 다른 날(날짜 묶음, 묶음 순서 = 묶음 최고 점수).
 */
data class SimilarConfig(
    val topK: Int = 300,
    val minCosine: Float = 0.72f,
    val originalCosine: Float = 0.95f,
    val originalHamming: Int = 10,
    val aspectTolerance: Float = 0.02f,
)

class SimilarRanker(private val config: SimilarConfig = SimilarConfig()) {
    fun split(basis: SimilarBasis?, candidates: List<SimilarCandidate>): SimilarSplit {
        val kept = candidates.filter { it.cosine >= config.minCosine }.sortedByDescending { it.cosine }
        val originals = ArrayList<Pair<SimilarCandidate, Pair<Float, Float>>>()
        val rest = ArrayList<SimilarCandidate>()
        for (c in kept) {
            val ratio = basis?.let { originalRatio(it, c) }
            if (ratio != null) originals += c to ratio else rest += c
        }
        val sameDay = rest.filter { basis?.dayKey != null && it.dayKey == basis.dayKey }
        val other = rest.filter { basis?.dayKey == null || it.dayKey != basis.dayKey }
            .groupBy { it.dayKey }.map { (d, hs) -> d to hs.sortedByDescending { it.cosine } }
            .sortedByDescending { (_, hs) -> hs.first().cosine }
        return SimilarSplit(originals, sameDay, other)
    }

    private fun originalRatio(b: SimilarBasis, c: SimilarCandidate): Pair<Float, Float>? {
        if (c.cosine < config.originalCosine) return null
        val hb = b.dHash ?: return null
        val hc = c.dHash ?: return null
        if (ImageQuality.hamming(hb, hc) > config.originalHamming) return null
        if (b.width <= 0 || b.height <= 0 || c.width <= 0 || c.height <= 0) return null
        val ab = b.width.toFloat() / b.height
        val ac = c.width.toFloat() / c.height
        if (abs(ab - ac) / ab >= config.aspectTolerance) return null
        val px = (c.width.toFloat() * c.height) / (b.width.toFloat() * b.height)
        val size = if (b.sizeBytes > 0) c.sizeBytes.toFloat() / b.sizeBytes else 1f
        return if (px > 1f || (px >= 1f && size > 1f)) px to size else null
    }
}
