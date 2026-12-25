package app.potoq.core.common.diag

/**
 * 사용 기록 포트(ADR-0012). 디버그만 실제로 남기고(앱 전용 `diag.db`), 벤치마크·릴리스는 [None].
 * 금지: 파일 경로·파일명·OCR/메모 글자·위치 좌표. media id 와 개수는 된다. 검색어 원문은 디버그만.
 * 호출은 빨라야 한다(구현은 쓰기를 뒤로 미룬다). 화면·ViewModel 에서 바로 불러도 된다.
 */
interface UsageLog {
    fun record(event: UsageEvent)

    fun screen(name: String) = record(UsageEvent.Screen(name))
    fun action(name: String, count: Int = 1, ms: Long? = null) = record(UsageEvent.Action(name, count, ms))
    fun search(kind: String, query: String, results: Int, ms: Long) = record(UsageEvent.Search(kind, query, results, ms))
    fun timing(name: String, ms: Long) = record(UsageEvent.Timing(name, ms))
    fun error(area: String, kind: String, cause: String? = null) = record(UsageEvent.Error(area, kind, cause))

    /** 벤치마크·릴리스: 아무것도 남기지 않는다. */
    object None : UsageLog {
        override fun record(event: UsageEvent) = Unit
    }
}

sealed interface UsageEvent {
    /** 화면 보기. [name] 은 내비게이션 키 이름 정도(사진 id 넣지 않음). */
    data class Screen(val name: String) : UsageEvent

    /** 동작(삭제, 앨범에 담기, 공유 …)과 장수. */
    data class Action(val name: String, val count: Int, val ms: Long?) : UsageEvent

    /** 검색. [query] 는 디버그 저장소에만 들어간다. */
    data class Search(val kind: String, val query: String, val results: Int, val ms: Long) : UsageEvent

    /** 걸린 시간(첫 화면, 뷰어 열기 …). */
    data class Timing(val name: String, val ms: Long) : UsageEvent

    /** 오류 종류와 원인 요약(예외 이름, 코드). 메시지 원문에 경로가 섞일 수 있으면 넣지 않는다. */
    data class Error(val area: String, val kind: String, val cause: String?) : UsageEvent
}
