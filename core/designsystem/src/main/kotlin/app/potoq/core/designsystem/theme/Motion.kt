package app.potoq.core.designsystem.theme

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntOffset

/**
 * 화면 전환 값(Material 모션 패턴). 화면 전환 숫자는 여기에만 둔다(컴포넌트 안 애니메이션은 [PotoqMotion]).
 * - 목록 → 상세: 컨테이너 변형(공유 경계). 경계는 [CONTAINER_MS], 안의 내용은 [CONTAINER_FADE_MS] 교차 페이드.
 * - 계층 이동: 공유 X축(가로 [X_SHIFT] 밀기 + 페이드, [X_AXIS_MS]).
 * - 탭 전환: 페이드 스루(나가는 화면 [THROUGH_OUT_MS] 사라짐 → 들어오는 화면 [THROUGH_IN_MS] 나타남 + [THROUGH_SCALE] 에서 커짐).
 * - 대화상자·시트: 페이드([DIALOG_FADE_MS], 창 애니메이션 res/anim/potoq_dialog_fade_*.xml 과 같은 값).
 */
object PotoqTransitions {
    const val X_AXIS_MS = 300
    const val X_SHIFT = 0.1f
    /** 공유 X축의 페이드 몫: 나가는 화면이 앞 35% 에 사라지고 들어오는 화면이 나머지에 나타난다. */
    const val X_FADE_OUT_MS = 105
    const val X_FADE_IN_MS = X_AXIS_MS - X_FADE_OUT_MS

    const val THROUGH_OUT_MS = 90
    const val THROUGH_IN_MS = 210
    const val THROUGH_SCALE = 0.92f

    const val CONTAINER_MS = 300
    const val CONTAINER_FADE_MS = 150

    const val DIALOG_FADE_MS = 150

    /** 공유 X축. [forward] = 쌓기(들어오는 화면이 +10% 에서), 아니면 되돌아가기(-10% 에서). */
    fun sharedXAxis(forward: Boolean): ContentTransform {
        val sign = if (forward) 1 else -1
        val slide = tween<IntOffset>(X_AXIS_MS, easing = FastOutSlowInEasing)
        val enter = slideInHorizontally(slide) { (it * X_SHIFT).toInt() * sign } +
            fadeIn(tween(X_FADE_IN_MS, delayMillis = X_FADE_OUT_MS, easing = LinearOutSlowInEasing))
        val exit = slideOutHorizontally(slide) { -(it * X_SHIFT).toInt() * sign } +
            fadeOut(tween(X_FADE_OUT_MS, easing = FastOutLinearInEasing))
        return enter togetherWith exit
    }

    /** 페이드 스루(탭). 밀기 없음. */
    fun fadeThrough(): ContentTransform {
        val enter = fadeIn(tween(THROUGH_IN_MS, delayMillis = THROUGH_OUT_MS, easing = LinearOutSlowInEasing)) +
            scaleIn(tween(THROUGH_IN_MS, delayMillis = THROUGH_OUT_MS, easing = LinearOutSlowInEasing), initialScale = THROUGH_SCALE)
        val exit = fadeOut(tween(THROUGH_OUT_MS, easing = FastOutLinearInEasing))
        return enter togetherWith exit
    }

    /**
     * 컨테이너 변형으로 여는 화면 전체. 모양은 공유 경계가 그리고, 짝이 없으면(썸네일이 화면 밖) 이 페이드만 남는다.
     * 목록 화면은 전환이 끝날 때까지 그대로 둔다.
     */
    fun containerOpen(): ContentTransform =
        fadeIn(tween(CONTAINER_FADE_MS)) togetherWith holdFor(CONTAINER_MS)

    /** 컨테이너 변형으로 닫기: 상세가 위에서 사라지고(짝이 있으면 썸네일로 줄어들며) 목록은 바로 아래에. */
    fun containerClose(): ContentTransform =
        (EnterTransition.None togetherWith fadeOut(tween(CONTAINER_FADE_MS, delayMillis = CONTAINER_MS - CONTAINER_FADE_MS)))
            .apply { targetContentZIndex = -1f }

    /** 나가는 화면을 [ms] 동안 그대로 둔다(ExitTransition.KeepUntilTransitionsFinished 는 공개 API 가 아니다). */
    private fun holdFor(ms: Int): ExitTransition = fadeOut(tween(ms), targetAlpha = 1f)

    /** 공유 경계가 움직이는 곡선. */
    val containerBounds: FiniteAnimationSpec<Rect> = tween(CONTAINER_MS, easing = FastOutSlowInEasing)

    /** 공유 경계 안의 내용: 들어오는 쪽 나타남 / 나가는 쪽 사라짐. */
    val containerEnter: EnterTransition = fadeIn(tween(CONTAINER_FADE_MS, easing = LinearOutSlowInEasing))
    val containerExit: ExitTransition = fadeOut(tween(CONTAINER_FADE_MS, easing = FastOutLinearInEasing))
}
