package app.potoq.core.data.viewer

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 같은 열쇠로 짧은 시간 안에 두 번 부르면 한 번만 계산한다(슬롯 하나). 동시에 부르면 뒤 호출은 앞 계산을 기다린다.
 * 뷰어를 열 때 시작 위치(startIndex)와 첫 페이지(pagerSource)가 같은 목록을 쓰게 하려는 것. 오래된 값은 [ttlMs] 뒤 버린다.
 */
internal class RecentOnce<K : Any, V : Any>(private val ttlMs: Long, private val nowMs: () -> Long) {
    private class Slot<K, V>(val key: K, val atMs: Long, val value: V)

    private val lock = Mutex()
    private var slot: Slot<K, V>? = null

    suspend fun get(key: K, compute: suspend () -> V): V = lock.withLock {
        slot?.takeIf { it.key == key && nowMs() - it.atMs < ttlMs }?.let { return@withLock it.value }
        val value = compute()
        slot = Slot(key, nowMs(), value)
        value
    }
}
