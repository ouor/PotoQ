package app.potoq.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

/**
 * 앱 테마 진입점. M0 뼈대: Material 3 기본값.
 * 색·글꼴·모양 토큰은 UI 담당이 `docs/dev/design/DESIGN_SYSTEM.md` 대로 이 모듈에 채운다.
 */
@Composable
fun PotoqTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) darkColorScheme() else lightColorScheme(),
        content = content,
    )
}
