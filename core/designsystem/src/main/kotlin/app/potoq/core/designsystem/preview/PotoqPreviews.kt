package app.potoq.core.designsystem.preview

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import app.potoq.core.designsystem.PotoqTheme

/** 컴포넌트 프리뷰 3종: 라이트 / 다크 / 시스템 글꼴 200% (DESIGN_SYSTEM 3.4). */
@Preview(name = "라이트", locale = "ko", showBackground = true, widthDp = 412)
@Preview(name = "다크", locale = "ko", showBackground = true, widthDp = 412, uiMode = Configuration.UI_MODE_NIGHT_YES or Configuration.UI_MODE_TYPE_NORMAL)
@Preview(name = "글꼴 200%", locale = "ko", showBackground = true, widthDp = 412, fontScale = 2f)
annotation class PotoqPreviews

/** 프리뷰 바탕. 프리뷰의 uiMode 를 따라 라이트/다크 테마를 고른다. */
@Composable
fun PreviewSurface(largeScreen: Boolean = false, content: @Composable () -> Unit) {
    PotoqTheme(darkTheme = isSystemInDarkTheme(), largeScreen = largeScreen) {
        Box(Modifier.background(MaterialTheme.colorScheme.surface)) { content() }
    }
}
