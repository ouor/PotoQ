package app.potoq.core.data.viewer

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 같은 열쇠로 짧은 시간 안에 두 번 부르면 한 번만 계산한다(슬롯 하나). 동시에 부르면 뒤 호출은 앞 계산을 기다린다.
 * 뷰어를 열 때 시작 위치(startIndex)와 첫 페이지(pagerSource)가 같은 목록을 쓰게 하려는 것. 오래된 값은 [ttlMs] 뒤 버린다.
 * 값은 [uses] 번(계산한 호출 포함) 쓰면 버린다(리뷰 8): 닫았다 3초 안에 다시 열어도 그 사이 지운 사진이 남은
 * 옛 목록을 쓰지 않는다.
 */
internal class RecentOnce<K : Any, V : Any>(private val ttlMs: Long, private val uses: Int = 2, private val nowMs: () -> Long) {
    private class Slot<K, V>(val key: K, val atMs: Long, val value: V, var left: Int)

    private val lock = Mutex()
    private var slot: Slot<K, V>? = null

    suspend fun get(key: K, compute: suspend () -> V): V = lock.withLock {
        slot?.takeIf { it.key == key && it.left > 0 && nowMs() - it.atMs < ttlMs }?.let { s ->
            s.left--
            if (s.left <= 0) slot = null
            return@withLock s.value
        }
        val value = compute()
        slot = if (uses > 1) Slot(key, nowMs(), value, uses - 1) else null
        value
    }
}
