package app.potoq.core.designsystem.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 간격(4.1). 화면 좌우 여백 = [l], 시트·첫 실행 = [xl]. 사진 그리드는 여백 없음. */
object PotoqSpacing {
    val xs: Dp = 4.dp
    val s: Dp = 8.dp
    val m: Dp = 12.dp
    val l: Dp = 16.dp
    val xl: Dp = 24.dp
    val xxl: Dp = 32.dp
}

/** 모양(5장). none(0) = 사진 그리드 칸·뷰어. */
internal val PotoqShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * 치수. "큰 화면"(8.1)에서 터치 영역과 기본 열이 바뀐다.
 * @property largeScreen 설정 › 보기 › 큰 화면.
 */
@Immutable
data class PotoqDimens(
    val largeScreen: Boolean = false,
    val touchTarget: Dp = if (largeScreen) 56.dp else 48.dp,
    val topBarHeight: Dp = 64.dp,
    val navBarHeight: Dp = 80.dp,
    val actionBarHeight: Dp = if (largeScreen) 88.dp else 80.dp,
    val bigButtonHeight: Dp = 56.dp,
    val gridGap: Dp = 2.dp,
    val defaultGridColumns: Int = if (largeScreen) 3 else 4,
)

internal val LocalPotoqDimens = staticCompositionLocalOf { PotoqDimens() }

/** 모션(7장). M3 토큰 그대로, 장식 애니메이션 금지. */
object PotoqMotion {
    const val SHORT = 150
    const val MEDIUM = 300
    const val MEDIUM_EXIT = 200
    const val LONG = 400
    val Standard: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EmphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerate: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
}
