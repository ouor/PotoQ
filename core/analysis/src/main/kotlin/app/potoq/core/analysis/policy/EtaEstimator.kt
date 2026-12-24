package app.potoq.core.analysis.policy

/** 최근 처리 속도(지수 평균)로 남은 시간을 낸다(X-03). 쉬는 동안의 시간은 넣지 않는다. */
class EtaEstimator(private val alpha: Double = 0.2) {
    private var perItemMs: Double? = null

    fun record(items: Int, elapsedMs: Long) {
        if (items <= 0 || elapsedMs <= 0) return
        val sample = elapsedMs.toDouble() / items
        perItemMs = perItemMs?.let { it * (1 - alpha) + sample * alpha } ?: sample
    }

    fun etaMs(remaining: Int): Long? = perItemMs?.let { (it * remaining).toLong() }

    fun reset() {
        perItemMs = null
    }
}
