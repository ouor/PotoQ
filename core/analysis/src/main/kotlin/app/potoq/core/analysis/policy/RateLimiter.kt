package app.potoq.core.analysis.policy

/**
 * 초당 최대 장수를 지키게 다음 처리까지 쉴 시간을 알려준다. 처리가 상한보다 느리면 쉬지 않는다.
 * [now] 는 단조 시계(ms).
 */
class RateLimiter(private val now: () -> Long) {
    private var nextAllowed = 0L

    /** 한 장 처리 직전에 부른다. 쉬어야 할 ms 를 돌려준다(0 이면 바로). */
    fun acquire(maxPerSecond: Double): Long {
        if (maxPerSecond <= 0) return Long.MAX_VALUE
        val interval = (1000.0 / maxPerSecond).toLong()
        val t = now()
        val wait = (nextAllowed - t).coerceAtLeast(0)
        nextAllowed = maxOf(t, nextAllowed) + interval
        return wait
    }

    fun reset() {
        nextAllowed = 0
    }
}
