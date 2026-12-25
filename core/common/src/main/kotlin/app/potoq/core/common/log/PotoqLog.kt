package app.potoq.core.common.log

/**
 * 로컬 전용 로그(ARCHITECTURE 6장, 13.4). 파일·외부 전송 없음. 태그는 영역 이름(`Sync`, `Ml` …), sink 가 `Potoq/` 를 붙인다.
 * 사진 경로·파일명·검색어 외 사용자 글자는 넣지 않는다.
 * - 앱이 시작할 때 [sink] 를 정한다(디버그: logcat, 벤치마크·릴리스: 아무것도 안 함, 수준 [Priority.OFF]).
 * - [level] 미만이면 메시지 람다를 평가하지 않는다. 디버그는 실행 중 `log level d|i|w|e` 로 바꾼다.
 */
object PotoqLog {
    fun interface Sink {
        fun log(priority: Priority, tag: String, message: String, error: Throwable?)
    }

    /** 순서가 곧 수준. [OFF] 는 수준으로만 쓰고 sink 로는 가지 않는다. */
    enum class Priority { DEBUG, INFO, WARN, ERROR, OFF }

    @Volatile
    var sink: Sink = Sink { _, _, _, _ -> }

    @Volatile
    var level: Priority = Priority.DEBUG

    fun isLoggable(priority: Priority): Boolean = priority != Priority.OFF && priority >= level

    fun d(tag: String, message: () -> String) = emit(Priority.DEBUG, tag, null, message)
    fun i(tag: String, message: () -> String) = emit(Priority.INFO, tag, null, message)
    fun w(tag: String, error: Throwable? = null, message: () -> String) = emit(Priority.WARN, tag, error, message)
    fun e(tag: String, error: Throwable? = null, message: () -> String) = emit(Priority.ERROR, tag, error, message)

    private fun emit(priority: Priority, tag: String, error: Throwable?, message: () -> String) {
        if (isLoggable(priority)) sink.log(priority, tag, message(), error)
    }
}
