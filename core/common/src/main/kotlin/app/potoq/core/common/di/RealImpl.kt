package app.potoq.core.common.di

import javax.inject.Qualifier

/**
 * 도메인 인터페이스의 **실제 구현** 바인딩 표시(`:core:data` 가 `@Binds @RealImpl` 로 전부 등록).
 * `:app` 디버그 빌드는 디버그 메뉴 설정대로 실제/가짜(`:core:testing`)를 고르고, 릴리스 빌드는 이것을
 * 그대로 바인딩한다. 구현이 빠지면 두 빌드 모두 Dagger 가 컴파일 때 실패한다(ARCHITECTURE 3.3, 5.1).
 */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class RealImpl
