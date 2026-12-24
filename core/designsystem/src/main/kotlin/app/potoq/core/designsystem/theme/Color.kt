package app.potoq.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/* DESIGN_SYSTEM 2.2 — M3 색 역할. 시안 tokens.css 와 1:1. */

internal val LightColors: ColorScheme = lightColorScheme(
    primary = Color(0xFF1F5BD1),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCE5FF),
    onPrimaryContainer = Color(0xFF0A2A6E),
    secondary = Color(0xFF535F75),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDFE5F1),
    onSecondaryContainer = Color(0xFF182233),
    tertiary = Color(0xFF1D7348),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFCFEFDC),
    onTertiaryContainer = Color(0xFF06341D),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF5C0A0A),
    background = Color(0xFFFAFAFC),
    onBackground = Color(0xFF1A1C20),
    surface = Color(0xFFFAFAFC),
    onSurface = Color(0xFF1A1C20),
    surfaceVariant = Color(0xFFE2E4EA),
    onSurfaceVariant = Color(0xFF464A53),
    surfaceTint = Color(0xFF1F5BD1),
    surfaceDim = Color(0xFFD9DADF),
    surfaceBright = Color(0xFFFAFAFC),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF4F5F8),
    surfaceContainer = Color(0xFFEEF0F4),
    surfaceContainerHigh = Color(0xFFE8EAEF),
    surfaceContainerHighest = Color(0xFFE2E4EA),
    outline = Color(0xFF767A84),
    outlineVariant = Color(0xFFC6C9D1),
    inverseSurface = Color(0xFF2E3035),
    inverseOnSurface = Color(0xFFF0F1F4),
    inversePrimary = Color(0xFFB0C6FF),
    scrim = Color(0xFF000000),
)

internal val DarkColors: ColorScheme = darkColorScheme(
    primary = Color(0xFFB0C6FF),
    onPrimary = Color(0xFF0A2A6E),
    primaryContainer = Color(0xFF1C4296),
    onPrimaryContainer = Color(0xFFDCE5FF),
    secondary = Color(0xFFBBC6DC),
    onSecondary = Color(0xFF253045),
    secondaryContainer = Color(0xFF3B4659),
    onSecondaryContainer = Color(0xFFD8E2F8),
    tertiary = Color(0xFF8AD6AA),
    onTertiary = Color(0xFF003920),
    tertiaryContainer = Color(0xFF0E5232),
    onTertiaryContainer = Color(0xFFCFEFDC),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF111215),
    onBackground = Color(0xFFE3E3E8),
    surface = Color(0xFF111215),
    onSurface = Color(0xFFE3E3E8),
    surfaceVariant = Color(0xFF323539),
    onSurfaceVariant = Color(0xFFC5C7CF),
    surfaceTint = Color(0xFFB0C6FF),
    surfaceDim = Color(0xFF111215),
    surfaceBright = Color(0xFF37393E),
    surfaceContainerLowest = Color(0xFF0B0C0E),
    surfaceContainerLow = Color(0xFF191A1E),
    surfaceContainer = Color(0xFF1D1F23),
    surfaceContainerHigh = Color(0xFF272A2E),
    surfaceContainerHighest = Color(0xFF323539),
    outline = Color(0xFF8F919A),
    outlineVariant = Color(0xFF45484F),
    inverseSurface = Color(0xFFE3E3E8),
    inverseOnSurface = Color(0xFF2E3035),
    inversePrimary = Color(0xFF1F5BD1),
    scrim = Color(0xFF000000),
)

/** 다이내믹 컬러를 켜도 덮어쓰는 의미 색(2.1): tertiary·error 계열. */
internal fun ColorScheme.withFixedSemantics(fixed: ColorScheme): ColorScheme = copy(
    tertiary = fixed.tertiary,
    onTertiary = fixed.onTertiary,
    tertiaryContainer = fixed.tertiaryContainer,
    onTertiaryContainer = fixed.onTertiaryContainer,
    error = fixed.error,
    onError = fixed.onError,
    errorContainer = fixed.errorContainer,
    onErrorContainer = fixed.onErrorContainer,
)

/** 앱 확장 색(2.3). `PotoqTheme.colors.*` 로 읽는다. */
@Immutable
data class PotoqColors(
    val photoPlaceholder: Color,
    val selectionScrim: Color,
    val viewerBackground: Color,
    val onPhoto: Color,
    val photoScrimTop: Color,
    val photoScrimBottom: Color,
    val photoBadge: Color,
    val matchHighlight: Color,
    val onMatchHighlight: Color,
    val textBox: Color,
    val textBoxBorder: Color,
    val textBoxSelected: Color,
    val storageUsed: Color,
    val storageFreeUp: Color,
)

internal val LightPotoqColors = PotoqColors(
    photoPlaceholder = Color(0xFFE2E4EA),
    selectionScrim = Color.Black.copy(alpha = 0.16f),
    viewerBackground = Color.Black,
    onPhoto = Color.White,
    photoScrimTop = Color.Black.copy(alpha = 0.45f),
    photoScrimBottom = Color.Black.copy(alpha = 0.55f),
    photoBadge = Color.Black.copy(alpha = 0.60f),
    matchHighlight = Color(0xFFFFE58F),
    onMatchHighlight = Color(0xFF1A1C20),
    textBox = Color(0xFF1F5BD1).copy(alpha = 0.22f),
    textBoxBorder = Color(0xFF5A8CFF),
    textBoxSelected = Color(0xFF1F5BD1).copy(alpha = 0.50f),
    storageUsed = LightColors.secondary,
    storageFreeUp = LightColors.primary,
)

internal val DarkPotoqColors = LightPotoqColors.copy(
    photoPlaceholder = Color(0xFF272A2E),
    selectionScrim = Color.Black.copy(alpha = 0.30f),
    matchHighlight = Color(0xFF6B5500),
    onMatchHighlight = Color(0xFFFFF3C4),
    storageUsed = DarkColors.secondary,
    storageFreeUp = DarkColors.primary,
)

internal val LocalPotoqColors = staticCompositionLocalOf { LightPotoqColors }
