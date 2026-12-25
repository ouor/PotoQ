package app.potoq.core.media.log

import app.potoq.core.common.log.PotoqLog
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 코어 B 로그 태그(ARCHITECTURE 13.4). sink 가 `Potoq/` 를 붙인다(logcat `Potoq/Sync` 등). 사진 경로·파일명은 쓰지 않는다(media id 만).
 */
object MediaLog {
    const val SYNC = "Sync"
    const val MEDIA = "Media"
    const val DB = "Db"

    private class Slot(@Volatile var lastMs: Long, val suppressed: AtomicInteger = AtomicInteger())
    private val slots = ConcurrentHashMap<String, Slot>()

    /**
     * 같은 [key] 의 오류는 1분에 한 번만 남긴다(13.4 공통). 묶인 횟수는 다음 줄에 붙인다.
     * [nowMs] 는 시험용.
     */
    fun eThrottled(tag: String, key: String, error: Throwable? = null, nowMs: Long = System.currentTimeMillis(), message: () -> String) {
        val slot = slots.getOrPut(key) { Slot(NEVER) }
        synchronized(slot) {
            if (nowMs - slot.lastMs < WINDOW_MS) {
                slot.suppressed.incrementAndGet()
                return
            }
            slot.lastMs = nowMs
        }
        val skipped = slot.suppressed.getAndSet(0)
        PotoqLog.e(tag, error) { if (skipped > 0) "${message()} (+$skipped same in last minute)" else message() }
    }

    internal fun resetForTest() = slots.clear()

    private const val WINDOW_MS = 60_000L
    private const val NEVER = Long.MIN_VALUE / 2
}
