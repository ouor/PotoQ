package app.potoq.core.common.di

import javax.inject.Qualifier

/**
 * 도메인 인터페이스의 **실제 구현** 바인딩 표시(`:core:data`).
 *
 * `:core:data` 는 구현이 준비된 인터페이스만 `@Binds @RealImpl` 로 등록한다. `:app` 이 이 값을
 * `Optional` 로 받아, 디버그 빌드는 실제/가짜(`:core:testing`)를 디버그 메뉴 설정대로 고르고
 * 릴리스 빌드는 실제 구현만 쓴다. 이렇게 하면 UI 개발은 Fake 로 바로 시작하고, 코어 구현은
 * 하나씩 실제로 바꿔 끼울 수 있다(ARCHITECTURE 3.3, 5.1).
 */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class RealImpl
