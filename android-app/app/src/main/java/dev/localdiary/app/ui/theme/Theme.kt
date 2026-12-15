package dev.localdiary.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

private val LocalInkColors = staticCompositionLocalOf { ShanxinColors }

object Ink {
    val colors: DiaryColors
        @Composable
        @ReadOnlyComposable
        get() = LocalInkColors.current
}

private val InkColorScheme = lightColorScheme(
    primary = ShanxinColors.primary,
    onPrimary = ShanxinColors.onPrimary,
    primaryContainer = ShanxinColors.primary,
    onPrimaryContainer = ShanxinColors.onPrimary,
    secondary = ShanxinColors.accent,
    onSecondary = ShanxinColors.onAccent,
    secondaryContainer = ShanxinColors.panel,
    onSecondaryContainer = ShanxinColors.ink,
    tertiary = ShanxinColors.metal,
    onTertiary = ShanxinColors.onAccent,
    background = ShanxinColors.background,
    onBackground = ShanxinColors.ink,
    surface = ShanxinColors.background,
    onSurface = ShanxinColors.ink,
    surfaceVariant = ShanxinColors.panel,
    onSurfaceVariant = ShanxinColors.muted,
    surfaceTint = ShanxinColors.primary,
    inverseSurface = ShanxinColors.ink,
    inverseOnSurface = ShanxinColors.onAccent,
    error = ShanxinColors.accent,
    onError = ShanxinColors.onAccent,
    errorContainer = ShanxinColors.accent,
    onErrorContainer = ShanxinColors.onAccent,
    outline = ShanxinColors.ink.copy(alpha = 0.12f),
    outlineVariant = ShanxinColors.ink.copy(alpha = 0.08f),
    scrim = Color(0x99000000),
    inversePrimary = ShanxinColors.accent,
    surfaceBright = ShanxinColors.background,
    surfaceDim = ShanxinColors.panel,
    surfaceContainerLowest = ShanxinColors.background,
    surfaceContainerLow = ShanxinColors.background,
    surfaceContainer = ShanxinColors.panel,
    surfaceContainerHigh = ShanxinColors.panel,
    surfaceContainerHighest = ShanxinColors.panel,
)

@Composable
fun DiaryTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalInkColors provides ShanxinColors) {
        MaterialTheme(
            colorScheme = InkColorScheme,
            typography = InkMaterialTypography,
            shapes = InkShapes,
            content = content,
        )
    }
}
