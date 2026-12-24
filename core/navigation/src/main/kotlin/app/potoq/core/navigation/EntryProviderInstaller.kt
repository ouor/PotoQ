package app.potoq.core.navigation

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** 화면 이동. 구현은 `:app`(탭별 뒤로 가기 스택). feature 는 이것과 키만 안다. */
interface Navigator {
    /** 하단 탭 키면 그 탭으로(같은 탭이면 맨 위로), 아니면 현재 탭 스택에 쌓는다. */
    fun navigate(key: NavKey)

    /** 뒤로. 스택이 하나 남으면 이전 탭으로, 사진 탭이면 앱 종료는 시스템에 맡긴다. */
    fun goBack()

    /**
     * 뒤로 가면서 결과를 남긴다. 받는 화면이 아직 구독 전이면 하나까지 보관했다가 준다(DOMAIN_API 7.3).
     * 기본 구현은 결과를 버린다 — `:app` 이 덮어쓴다.
     */
    fun goBack(result: NavResult) = goBack()

    /** [requestKey] 결과. 한 번 전달된 결과는 다시 오지 않는다. 기본 구현은 아무것도 오지 않는다(`:app` 이 덮어씀). */
    fun results(requestKey: String): Flow<String> = emptyFlow()

    /**
     * 탭 신호: 현재 탭 아이콘을 다시 눌렀을 때, 또는 코드가 다른 탭에서 navigate(탭 키) 했을 때 그 탭 키.
     * 하단 막대로 다른 탭에 처음 들어갈 때는 오지 않는다. 받는 쪽: 사진 탭 = 맨 위로, 찾기 탭 = 검색창 포커스.
     * 기본 구현은 비어 있다(`:app` 이 덮어씀).
     */
    val tabSignals: Flow<NavKey> get() = emptyFlow()
}

/** 이전 화면으로 돌려주는 값. [payload] 는 키와 같은 규칙(원시값·encode() 문자열). requestKey 는 부르는 feature 가 상수로 정한다. */
data class NavResult(val requestKey: String, val payload: String)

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
