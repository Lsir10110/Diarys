package dev.localdiary.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver

/**
 * Color tokens from the "山信" theme in 01-山信-水墨手札.html.
 * Names mirror the CSS custom properties so future screens can trace a token
 * back to the reference.
 */
@Immutable
data class DiaryColors(
    val desk: Color,
    val background: Color,
    val ink: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val panel: Color,
    val primary: Color,
    val onPrimary: Color,
    val reader: Color,
    val book: Color,
    val paper: Color,
    val print: Color,
    val metal: Color,
) {
    /** color-mix(in srgb, ink 12%, transparent) */
    val edge: Color get() = ink.copy(alpha = 0.12f)

    /** color-mix(in srgb, accent 10%, background) */
    val wash: Color get() = accent.copy(alpha = 0.10f).compositeOver(background)
}

val ShanxinColors = DiaryColors(
    desk = Color(0xFFE0E2DB),
    background = Color(0xFFFAF8F1),
    ink = Color(0xFF283D37),
    muted = Color(0xFF717971),
    accent = Color(0xFFA34631),
    onAccent = Color(0xFFFFFAF1),
    panel = Color(0xFFF0EEE5),
    primary = Color(0xFF304F46),
    onPrimary = Color(0xFFFFFDF5),
    reader = Color(0xFFC7C6B5),
    book = Color(0xFF305349),
    paper = Color(0xFFFBF5E6),
    print = Color(0xFF433E32),
    metal = Color(0xFFAD573B),
)
