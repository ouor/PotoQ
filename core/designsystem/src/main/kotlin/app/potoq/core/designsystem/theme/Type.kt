package app.potoq.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.sp

/*
 * DESIGN_SYSTEM 3장. 시스템 글꼴, 숫자 고정폭(tnum), 한글 어절 단위 줄바꿈(LineBreak.Paragraph + WordBreak.Phrase).
 * 제목·라벨 600, 큰 제목 700.
 */
private val KoreanLineBreak = LineBreak(
    strategy = LineBreak.Strategy.HighQuality,
    strictness = LineBreak.Strictness.Strict,
    wordBreak = LineBreak.WordBreak.Phrase,
)

private fun style(size: Int, line: Int, weight: Int, tracking: Double = 0.0) = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight(weight),
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking.sp,
    fontFeatureSettings = "tnum",
    lineBreak = KoreanLineBreak,
)

internal val PotoqTypography = Typography(
    displayLarge = style(57, 64, 700, -0.5),
    displayMedium = style(45, 52, 700, -0.5),
    displaySmall = style(32, 40, 700, -0.5),
    headlineLarge = style(32, 40, 700, -0.4),
    headlineMedium = style(28, 36, 700, -0.4),
    headlineSmall = style(24, 32, 700, -0.3),
    titleLarge = style(22, 28, 700, -0.3),
    titleMedium = style(16, 24, 600, -0.2),
    titleSmall = style(14, 20, 600, -0.2),
    bodyLarge = style(16, 24, 400),
    bodyMedium = style(14, 21, 400),
    bodySmall = style(12, 17, 400),
    labelLarge = style(14, 20, 600),
    labelMedium = style(12, 16, 600),
    labelSmall = style(11, 16, 600),
)
