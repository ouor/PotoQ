package app.potoq.core.ui.common

import android.os.Trace
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 뷰어 열기 시간 측정 구간 `viewer.open`: 그리드 칸을 누른 순간 → 뷰어 첫 페이지 원본(full quality)이 그려진 프레임.
 * 벤치마크(TraceSectionMetric("viewer.open", Mode.First))가 200 ms 목표를 잰다. 탭과 끝이 다른 화면이라 비동기 구간.
 * 트레이싱이 꺼져 있으면 비용은 플래그 확인뿐이다. 동영상 페이지는 첫 화면이 그려지면 끝낸다.
 *
 * 안쪽 단계(`viewer.open.<phase>`, 같은 방식의 비동기 구간): 어디서 시간이 드는지 추적에서 바로 보이게 한다.
 * - [NAV]: 탭 → 뷰어 화면 첫 컴포지션(전환 시작)
 * - [DATA]: 뷰어 첫 컴포지션 → 페이저 목록·시작 위치 준비
 * - [IMAGE]: 현재 페이지 사진 그리기 시작 → 원본 표시
 */
object ViewerOpenTrace {
    const val SECTION = "viewer.open"
    const val NAV = "nav"
    const val DATA = "data"
    const val IMAGE = "image"

    private val open = AtomicInteger(0)
    private val cookies = AtomicInteger(0)
    private val phases = ConcurrentHashMap<String, Int>()

    /** 칸 탭. 이미 열린 구간이 있으면(연타) 그대로 둔다. */
    fun begin() {
        if (open.get() != 0) return
        val cookie = cookies.incrementAndGet()
        if (open.compareAndSet(0, cookie)) {
            Trace.beginAsyncSection(SECTION, cookie)
            beginPhase(NAV)
        }
    }

    /** 단계 시작. 열린 구간이 없거나 이미 시작한 단계면 무시. */
    fun beginPhase(phase: String) {
        if (open.get() == 0) return
        val cookie = cookies.incrementAndGet()
        if (phases.putIfAbsent(phase, cookie) == null) Trace.beginAsyncSection("$SECTION.$phase", cookie)
    }

    /** 단계 끝. 시작하지 않은 단계면 무시. */
    fun endPhase(phase: String) {
        phases.remove(phase)?.let { Trace.endAsyncSection("$SECTION.$phase", it) }
    }

    /** 첫 원본 프레임. 열린 구간이 없으면(다른 경로로 열린 뷰어, 페이지 넘김) 아무것도 안 한다. 남은 단계도 닫는다. */
    fun end() {
        val cookie = open.getAndSet(0)
        if (cookie == 0) return
        phases.keys.toList().forEach(::endPhase)
        Trace.endAsyncSection(SECTION, cookie)
    }
}
