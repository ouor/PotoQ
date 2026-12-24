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
import app.potoq.core.navigation.Navigator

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

class PotoqNavigator(private val state: NavigationState) : Navigator {
    override fun navigate(key: NavKey) {
        when (key) {
            state.currentTopLevelKey -> state.currentSubStack.run { if (size > 1) subList(1, size).clear() }
            in state.topLevelKeys -> state.topLevelStack.apply {
                if (key == state.startKey) clear() else remove(key)
                add(key)
            }
            else -> state.currentSubStack.apply {
                remove(key)
                add(key)
            }
        }
    }

    override fun goBack() {
        when {
            !state.isAtTopLevel -> state.currentSubStack.removeLastOrNull()
            state.currentTopLevelKey != state.startKey -> state.topLevelStack.removeLastOrNull()
            else -> Unit // 사진 탭 맨 아래: 시스템이 앱을 닫는다(NavDisplay onBack 이 처리하지 않음)
        }
    }
}
