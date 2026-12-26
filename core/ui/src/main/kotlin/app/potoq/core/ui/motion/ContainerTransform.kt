package app.potoq.core.ui.motion

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import app.potoq.core.designsystem.theme.PotoqTransitions
import app.potoq.core.model.MediaRef

/** 컨테이너 변형(목록 → 상세)의 짝 이름. 목록 칸과 상세 화면이 같은 값을 쓴다. */
sealed interface ContainerKey {
    /** 사진 칸 ↔ 뷰어. */
    data class Media(val ref: MediaRef) : ContainerKey

    /** 앨범 타일 ↔ 앨범 상세. [album] = `AlbumId.encode()`. */
    data class Album(val album: String) : ContainerKey

    /** 정리 카드 ↔ 그 목록·검토 화면. [kind] = `CleanupKind.name`. */
    data class Cleanup(val kind: String) : ContainerKey
}

/**
 * 지금(또는 방금) 일어나는 목록 ↔ 상세 전환의 짝. `:app` 의 내비게이터가 쌓기·되돌리기 때 정한다.
 * 목록 칸은 [active] 와 같은 칸만 공유 경계를 단다(칸마다 늘 달면 플링이 무거워진다).
 */
@Stable
class ContainerTransformState {
    /** 이번 전환의 짝. 목록 → 상세가 아닌 이동이면 null. */
    var active: ContainerKey? by mutableStateOf(null)

    /** 맨 위 뷰어가 지금 보여 주는 사진(넘기면 바뀐다). 뷰어를 닫을 때 그 사진 칸으로 돌아간다. 읽기만 하는 값이라 상태가 아니다. */
    var viewerRef: MediaRef? = null
}

/** `:app` 이 NavDisplay 를 감싼 SharedTransitionLayout 과 함께 내려준다. 없으면(미리보기·시험) 공유 경계 없이 그린다. */
val LocalSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }
val LocalContainerTransform = staticCompositionLocalOf<ContainerTransformState?> { null }

/**
 * 목록 칸 쪽: 이번 전환의 짝([ContainerTransformState.active])일 때만 공유 경계.
 * 화면에 없는 칸(스크롤로 밖)은 컴포지션에 없으니 짝이 없고, 상세는 페이드로 닫힌다.
 */
@Composable
fun Modifier.containerSource(key: ContainerKey, shape: Shape = RectangleShape): Modifier {
    val state = LocalContainerTransform.current ?: return this
    val on by remember(state, key) { derivedStateOf { state.active == key } }
    return if (on) sharedContainer(key, shape, background = null) else this
}

/**
 * 상세 화면 쪽(뷰어·앨범 상세·정리 목록의 맨 바깥): 늘 공유 경계. 짝이 없으면 공유 경계의 페이드만 남는다.
 * [background] = 변형 중 컨테이너 색(화면 바탕이 투명하면 아래 목록이 비치지 않게).
 */
@Composable
fun Modifier.containerDestination(key: ContainerKey?, background: Color?): Modifier =
    if (key == null) this else sharedContainer(key, RectangleShape, background)

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun Modifier.sharedContainer(key: ContainerKey, shape: Shape, background: Color?): Modifier {
    val shared = LocalSharedTransitionScope.current ?: return this
    val scope = LocalNavAnimatedContentScope.current
    val bounds = with(shared) {
        val clip = remember(shape) { OverlayClip(shape) }
        sharedBounds(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = scope,
            enter = PotoqTransitions.containerEnter,
            exit = PotoqTransitions.containerExit,
            boundsTransform = { _, _ -> PotoqTransitions.containerBounds },
            clipInOverlayDuringTransition = clip,
        )
    }
    return then(bounds).then(if (background != null) Modifier.background(background) else Modifier)
}
