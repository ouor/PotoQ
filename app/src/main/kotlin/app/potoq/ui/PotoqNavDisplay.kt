package app.potoq.ui

import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.ui.NavDisplay
import app.potoq.core.ui.motion.LocalContainerTransform
import app.potoq.core.ui.motion.LocalSharedTransitionScope
import app.potoq.navigation.NavMotion
import app.potoq.navigation.NavMotionTracker

/**
 * 본 화면의 NavDisplay: 전환은 [NavMotion] 이 [NavMotionTracker.move] 로 고른다.
 * 예측 뒤로 탐색 전환은 쓰지 않는다(매니페스트에서 끔): 뒤로는 popTransitionSpec 하나.
 */
@Composable
internal fun PotoqNavDisplay(
    entries: List<NavEntry<NavKey>>,
    motion: NavMotionTracker,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PotoqTransitionLayout(motion, modifier) {
        NavDisplay(
            entries = entries,
            modifier = Modifier.fillMaxSize(),
            sharedTransitionScope = this,
            transitionSpec = { NavMotion.transition(motion.move, pop = false) },
            popTransitionSpec = { NavMotion.transition(motion.move, pop = true) },
            predictivePopTransitionSpec = { NavMotion.transition(motion.move, pop = true) },
            onBack = onBack,
        )
    }
}

/**
 * NavDisplay 를 SharedTransitionLayout 으로 감싸 목록 칸 ↔ 상세 화면의 컨테이너 변형(공유 경계)을 쓸 수 있게 하고,
 * 화면들이 쓰는 공유 범위·짝 상태를 내려준다.
 */
@Composable
internal fun PotoqTransitionLayout(motion: NavMotionTracker, modifier: Modifier = Modifier, content: @Composable SharedTransitionScope.() -> Unit) {
    SharedTransitionLayout(modifier) {
        CompositionLocalProvider(LocalSharedTransitionScope provides this, LocalContainerTransform provides motion.container) {
            content()
        }
    }
}
