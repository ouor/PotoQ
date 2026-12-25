package app.potoq.core.ui.common

import android.os.Trace
import java.util.concurrent.atomic.AtomicInteger

/**
 * 뷰어 열기 시간 측정 구간 `viewer.open`: 그리드 칸을 누른 순간 → 뷰어 첫 페이지 원본(full quality)이 그려진 프레임.
 * 벤치마크(TraceSectionMetric("viewer.open", Mode.First))가 200 ms 목표를 잰다. 탭과 끝이 다른 화면이라 비동기 구간.
 * 트레이싱이 꺼져 있으면 비용은 플래그 확인뿐이다. 동영상 페이지는 썸네일이 그려지면 끝낸다.
 */
object ViewerOpenTrace {
    const val SECTION = "viewer.open"
    private val open = AtomicInteger(0)
    private val cookies = AtomicInteger(0)

    /** 칸 탭. 이미 열린 구간이 있으면(연타) 그대로 둔다. */
    fun begin() {
        if (open.get() != 0) return
        val cookie = cookies.incrementAndGet()
        if (open.compareAndSet(0, cookie)) Trace.beginAsyncSection(SECTION, cookie)
    }

    /** 첫 원본 프레임. 열린 구간이 없으면(다른 경로로 열린 뷰어, 페이지 넘김) 아무것도 안 한다. */
    fun end() {
        val cookie = open.getAndSet(0)
        if (cookie != 0) Trace.endAsyncSection(SECTION, cookie)
    }
}
