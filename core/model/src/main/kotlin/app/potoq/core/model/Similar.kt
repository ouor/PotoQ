package app.potoq.core.model

/** 비슷한 사진 한 장. [score] = 코사인 유사도(-1..1, 실제로는 0.5 이상). */
data class SimilarHit(val item: MediaItem, val score: Float)

/**
 * 원본으로 보이는 사진(R-02): 기준과 거의 같고 화소·용량이 더 큰 것.
 * [pixelRatio] = 후보 화소 수 / 기준 화소 수(예: 4.0 → "4배"), [sizeRatio] = 용량 비.
 */
data class OriginalCandidate(val item: MediaItem, val score: Float, val pixelRatio: Float, val sizeRatio: Float)

data class SimilarDayGroup(val dayKey: Int, val hits: List<SimilarHit>)

/**
 * 비슷한 사진 결과(SC-05, R-01~R-03).
 * @property basis 기준 사진(여러 장이면 평균 벡터, 최대 10장). 밖에서 받은 사진(R-04)이면 비어 있다.
 * @property available false 면 기준 사진이 아직 분석되지 않았거나 모델이 없다(결과 목록은 비어 있다).
 */
data class SimilarResult(
    val basis: List<MediaRef>,
    val originals: List<OriginalCandidate>,
    val sameDay: List<SimilarHit>,
    val otherDays: List<SimilarDayGroup>,
    val coverage: AnalysisCoverage,
    val available: Boolean,
) {
    val isEmpty: Boolean get() = originals.isEmpty() && sameDay.isEmpty() && otherDays.isEmpty()
}
