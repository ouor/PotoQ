package app.potoq.core.navigation

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey

/** 화면 이동. 구현은 `:app`(탭별 뒤로 가기 스택). feature 는 이것과 키만 안다. */
interface Navigator {
    /** 하단 탭 키면 그 탭으로(같은 탭이면 맨 위로), 아니면 현재 탭 스택에 쌓는다. */
    fun navigate(key: NavKey)

    /** 뒤로. 스택이 하나 남으면 이전 탭으로, 사진 탭이면 앱 종료는 시스템에 맡긴다. */
    fun goBack()
}

/**
 * feature 가 자기 화면을 등록하는 진입점(ADR-0011). feature 모듈에서
 *
 * ```
 * @Module @InstallIn(ActivityRetainedComponent::class)
 * object PhotosEntryModule {
 *     @Provides @IntoSet
 *     fun entries(): EntryProviderInstaller = EntryProviderInstaller { navigator ->
 *         entry<PhotosKey> { PhotosScreen(onOpen = { navigator.navigate(ViewerKey(it)) }) }
 *     }
 * }
 * ```
 *
 * `:app` 은 `Set<EntryProviderInstaller>` 를 모아 `NavDisplay` 의 entryProvider 에 넘길 뿐이다.
 */
fun interface EntryProviderInstaller {
    fun EntryProviderScope<NavKey>.install(navigator: Navigator)
}
