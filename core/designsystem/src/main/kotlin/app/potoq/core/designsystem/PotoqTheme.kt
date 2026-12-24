package app.potoq.core.designsystem

import app.potoq.core.designsystem.theme.*

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * Potoq 테마(DESIGN_SYSTEM 2~8장).
 *
 * @param dynamicColor 설정 › "배경화면 색 따르기". 켜도 primary·secondary·surface 계열만 가져오고
 *   의미 색(tertiary·error)과 [PotoqColors] 는 고정.
 * @param largeScreen 설정 › "큰 화면": 기본 3열, 터치 56dp.
 */
@Composable
fun PotoqTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    largeScreen: Boolean = false,
    content: @Composable () -> Unit,
) {
    val fixed = if (darkTheme) DarkColors else LightColors
    val context = LocalContext.current
    val scheme = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val dyn = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dyn.withFixedSemantics(fixed)
    } else {
        fixed
    }
    val dimens = remember(largeScreen) { PotoqDimens(largeScreen = largeScreen) }
    CompositionLocalProvider(
        LocalPotoqColors provides if (darkTheme) DarkPotoqColors else LightPotoqColors,
        LocalPotoqDimens provides dimens,
    ) {
        MaterialTheme(colorScheme = scheme, typography = PotoqTypography, shapes = PotoqShapes, content = content)
    }
}

/** 뷰어·비교 보기: 테마와 관계없이 검정 배경 + 다크 색표(2.1). */
@Composable
fun PotoqViewerTheme(content: @Composable () -> Unit) {
    val dimens = PotoqTheme.dimens
    CompositionLocalProvider(LocalPotoqColors provides DarkPotoqColors, LocalPotoqDimens provides dimens) {
        MaterialTheme(
            colorScheme = DarkColors.copy(surface = DarkPotoqColors.viewerBackground, background = DarkPotoqColors.viewerBackground),
            typography = PotoqTypography,
            shapes = PotoqShapes,
            content = content,
        )
    }
}

/** M3 밖 토큰 접근점. */
object PotoqTheme {
    val colors: PotoqColors
        @Composable @ReadOnlyComposable get() = LocalPotoqColors.current

    val dimens: PotoqDimens
        @Composable @ReadOnlyComposable get() = LocalPotoqDimens.current

    val spacing: PotoqSpacing get() = PotoqSpacing
}
