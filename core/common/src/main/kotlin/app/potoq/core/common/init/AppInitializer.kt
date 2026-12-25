package app.potoq.core.common.init

/**
 * 앱 시작 때 한 번 도는 초기화(ARCHITECTURE 3.2·12). `:core:data` 가 `@IntoSet` 으로 등록하고
 * `PotoqApplication.onCreate` 가 전부 부른다. 화면이 어떤 Flow 를 구독하는지와 상관없이 시작된다.
 * 메인 스레드에서 불린다: 무거운 일은 각자 자기 스코프로 넘긴다.
 */
fun interface AppInitializer {
    fun init()
}
