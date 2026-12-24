package app.potoq.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/**
 * 글꼴 배율 상한(DESIGN_SYSTEM 3.4). 하단 탭·동작 막대 라벨 1.5배, 사진 위 표지 1.3배.
 */
@Composable
fun ClampFontScale(max: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    if (density.fontScale <= max) {
        content()
    } else {
        CompositionLocalProvider(LocalDensity provides Density(density.density, max), content = content)
    }
}

/** 시스템 글꼴 배율. 1.3 이상이면 분할 버튼이 드롭다운으로 바뀌는 등 레이아웃 분기에 쓴다. */
val fontScaleNow: Float
    @Composable get() = LocalDensity.current.fontScale
