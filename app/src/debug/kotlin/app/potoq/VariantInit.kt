package app.potoq

import android.app.Application
import android.os.StrictMode
import android.util.Log
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.testing.fake.FakePlatformHandle
import app.potoq.core.ui.PlatformRequestPolicy

/**
 * 디버그 빌드 초기화.
 * - 런타임 네트워크 검사(ARCHITECTURE 6장): 태그 없는 소켓을 열면 즉시 종료. `:core:download` 는
 *   `TrafficStats.setThreadStatsTag` 로 태그를 붙인다 — 그 밖의 연결은 존재하면 안 된다.
 * - 로그는 logcat 으로만.
 * - Fake 저장소의 가짜 시스템 확인 요청만 즉시 승인(그 밖의 모르는 요청은 릴리스와 같이 거절).
 */
internal object VariantInit {
    fun onCreate(app: Application) {
        PlatformRequestPolicy.approveUnknown = { it is FakePlatformHandle }
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectUntaggedSockets()
                .penaltyLog()
                .penaltyDeath()
                .build(),
        )
        PotoqLog.sink = PotoqLog.Sink { priority, tag, message, error ->
            val level = when (priority) {
                PotoqLog.Priority.DEBUG -> Log.DEBUG
                PotoqLog.Priority.INFO -> Log.INFO
                PotoqLog.Priority.WARN -> Log.WARN
                PotoqLog.Priority.ERROR -> Log.ERROR
            }
            Log.println(level, "Potoq/$tag", if (error != null) "$message\n${Log.getStackTraceString(error)}" else message)
        }
    }
}
