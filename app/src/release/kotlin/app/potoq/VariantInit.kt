package app.potoq

import android.app.Application

/** 릴리스 빌드 초기화: 로그를 남기지 않는다(ARCHITECTURE 6장 로깅). 네트워크 연결 코드는 `:core:download` 밖에 없다. */
internal object VariantInit {
    @Suppress("UNUSED_PARAMETER")
    fun onCreate(app: Application) = Unit
}
