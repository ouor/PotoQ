package app.potoq

import android.app.Application
import app.potoq.core.common.log.PotoqLog

/**
 * 릴리스·벤치마크 초기화: 로그를 남기지 않는다(ADR-0012). 메시지 람다도 평가하지 않도록 수준을 끈다.
 * 네트워크 연결 코드는 `:core:download` 밖에 없다.
 */
internal object VariantInit {
    @Suppress("UNUSED_PARAMETER")
    fun onCreate(app: Application) {
        PotoqLog.level = PotoqLog.Priority.OFF
    }
}
