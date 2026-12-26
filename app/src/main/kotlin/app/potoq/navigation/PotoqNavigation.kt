/*
 * 탭별 뒤로 가기 스택. nowinandroid core/navigation 의 NavigationState·Navigator(Apache-2.0,
 * external/nowinandroid) 를 우리 구조에 맞게 줄여 옮겼다: 키는 :core:navigation, 상태는 :app.
 */
package app.potoq.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import app.potoq.core.navigation.NavResult
import app.potoq.core.navigation.Navigator
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.receiveAsFlow

/** 프로세스 종료·회전에도 남는 탭별 스택. */
@Composable
fun rememberNavigationState(startKey: NavKey, topLevelKeys: List<NavKey>): NavigationState {
    val topLevelStack = rememberNavBackStack(startKey)
    val subStacks = topLevelKeys.associateWith { rememberNavBackStack(it) }
    return remember(startKey, topLevelKeys) { NavigationState(startKey, topLevelStack, subStacks) }
}

class NavigationState(
    val startKey: NavKey,
    val topLevelStack: NavBackStack<NavKey>,
    val subStacks: Map<NavKey, NavBackStack<NavKey>>,
) {
    val currentTopLevelKey: NavKey by derivedStateOf { topLevelStack.last() }
    val topLevelKeys: Set<NavKey> get() = subStacks.keys
    val currentSubStack: NavBackStack<NavKey> get() = subStacks.getValue(currentTopLevelKey)
    val isAtTopLevel: Boolean by derivedStateOf { currentSubStack.size == 1 }
}

/** 탭 스택들을 NavDisplay 가 그릴 항목 목록으로(지나온 탭 순서대로 이어 붙임 → 뒤로 가기가 탭을 건너간다). */
@Composable
fun NavigationState.toEntries(entryProvider: (NavKey) -> NavEntry<NavKey>): SnapshotStateList<NavEntry<NavKey>> {
    val decorated = subStacks.mapValues { (_, stack) ->
        rememberDecoratedNavEntries(
            backStack = stack,
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
            entryProvider = entryProvider,
        )
    }
    return topLevelStack.flatMap { decorated[it].orEmpty() }.toMutableStateList()
}

class PotoqNavigator(
    private val state: NavigationState,
    /** 이동 종류·컨테이너 변형 짝(전환 사양이 읽는다). */
    val motion: NavMotionTracker = NavMotionTracker(),
) : Navigator {
    private val resultChannels = mutableMapOf<String, Channel<String>>()
    private val _tabSignals = MutableSharedFlow<NavKey>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val tabSignals: Flow<NavKey> = _tabSignals

    /** 코드에서 부른 이동. 탭 키면 그 탭으로 옮기고 탭 신호를 보낸다(DOMAIN_API 7.3). */
    override fun navigate(key: NavKey) {
        if (key in state.topLevelKeys) {
            switchTab(key)
            _tabSignals.tryEmit(key)
        } else {
            motion.onPush(state.currentSubStack.lastOrNull(), key)
            state.currentSubStack.apply {
                remove(key)
                add(key)
            }
        }
    }

    /** 하단 막대에서 탭을 눌렀을 때. 다른 탭에 처음 들어가면 신호 없음, 현재 탭을 다시 누르면 맨 위로 + 신호. */
    fun selectTab(key: NavKey) {
        val again = key == state.currentTopLevelKey
        switchTab(key)
        if (again) _tabSignals.tryEmit(key)
    }

    private fun switchTab(key: NavKey) {
        motion.onTab()
        if (key == state.currentTopLevelKey) {
            state.currentSubStack.run { if (size > 1) subList(1, size).clear() }
        } else {
            state.topLevelStack.apply {
                if (key == state.startKey) clear() else remove(key)
                add(key)
            }
        }
    }

    override fun goBack() {
        when {
            !state.isAtTopLevel -> {
                motion.onBack(state.currentSubStack.lastOrNull(), state.currentSubStack.getOrNull(state.currentSubStack.size - 2))
                state.currentSubStack.removeLastOrNull()
            }
            state.currentTopLevelKey != state.startKey -> {
                motion.onTab() // 탭 맨 아래에서 뒤로 = 앞 탭으로: 탭 전환과 같은 페이드 스루
                state.topLevelStack.removeLastOrNull()
            }
            else -> Unit // 사진 탭 맨 아래: 시스템이 앱을 닫는다(NavDisplay onBack 이 처리하지 않음)
        }
    }

    override fun goBack(result: NavResult) {
        channel(result.requestKey).trySend(result.payload)
        goBack()
    }

    /** 결과는 하나까지 보관(CONFLATED): 받는 화면이 아직 구독 전이어도 돌아오면 받는다. 한 번 받으면 사라진다. */
    override fun results(requestKey: String): Flow<String> = channel(requestKey).receiveAsFlow()

    private fun channel(requestKey: String) = resultChannels.getOrPut(requestKey) { Channel(Channel.CONFLATED) }
}
