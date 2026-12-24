package app.potoq.core.common.log

/**
 * 로컬 전용 로그(ARCHITECTURE 6장 로깅). 파일·외부 전송 없음.
 * 사진 경로·검색어·메모는 넣지 않는다. 앱이 시작할 때 [sink] 를 정한다(디버그: logcat, 릴리스: 아무것도 안 함).
 */
object PotoqLog {
    fun interface Sink {
        fun log(priority: Priority, tag: String, message: String, error: Throwable?)
    }

    enum class Priority { DEBUG, INFO, WARN, ERROR }

    @Volatile
    var sink: Sink = Sink { _, _, _, _ -> }

    fun d(tag: String, message: () -> String) = sink.log(Priority.DEBUG, tag, message(), null)
    fun i(tag: String, message: () -> String) = sink.log(Priority.INFO, tag, message(), null)
    fun w(tag: String, error: Throwable? = null, message: () -> String) = sink.log(Priority.WARN, tag, message(), error)
    fun e(tag: String, error: Throwable? = null, message: () -> String) = sink.log(Priority.ERROR, tag, message(), error)
}
