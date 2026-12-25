package app.potoq

import android.app.Application
import android.os.StrictMode
import android.util.Log
import app.potoq.core.common.log.PotoqLog
import app.potoq.core.testing.fake.FakePlatformHandle
import app.potoq.core.ui.PlatformRequestPolicy
import app.potoq.debug.diag.DiagPrefs

/**
 * 디버그 빌드 초기화.
 * - 런타임 네트워크 검사(ARCHITECTURE 6장): 태그 없는 소켓을 열면 즉시 종료. `:core:download` 는
 *   `TrafficStats.setThreadStatsTag` 로 태그를 붙인다 — 그 밖의 연결은 존재하면 안 된다.
 * - 로그는 logcat 으로만(태그 `Potoq/<영역>`). 수준은 `log level` 명령으로 바꾼 값을 이어 쓴다(기본 d).
 * - Fake 저장소의 가짜 시스템 확인 요청만 즉시 승인(그 밖의 모르는 요청은 릴리스와 같이 거절).
 */
@Suppress("PotoqDirectLog") // 유일한 logcat sink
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
        PotoqLog.level = DiagPrefs.level(app)
        PotoqLog.sink = PotoqLog.Sink { priority, tag, message, error ->
            val level = when (priority) {
                PotoqLog.Priority.DEBUG -> Log.DEBUG
                PotoqLog.Priority.INFO -> Log.INFO
                PotoqLog.Priority.WARN -> Log.WARN
                PotoqLog.Priority.ERROR, PotoqLog.Priority.OFF -> Log.ERROR
            }
            Log.println(level, "Potoq/$tag", if (error != null) "$message\n${Log.getStackTraceString(error)}" else message)
        }
    }
}
