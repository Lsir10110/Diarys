package dev.localdiary.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

private fun sans(
    size: TextUnit,
    weight: FontWeight,
    lineHeight: TextUnit,
    letterSpacing: TextUnit,
): TextStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = weight,
    fontSize = size,
    lineHeight = lineHeight,
    letterSpacing = letterSpacing,
)

private fun serif(
    size: TextUnit,
    weight: FontWeight,
    lineHeight: TextUnit,
    letterSpacing: TextUnit,
): TextStyle = TextStyle(
    fontFamily = FontFamily.Serif,
    fontWeight = weight,
    fontSize = size,
    lineHeight = lineHeight,
    letterSpacing = letterSpacing,
)

val InkMaterialTypography = Typography(
    displayLarge = serif(51.sp, FontWeight.Normal, 49.98.sp, (-2).sp),
    displayMedium = serif(29.sp, FontWeight.SemiBold, 41.76.sp, 0.7.sp),
    displaySmall = serif(23.sp, FontWeight.SemiBold, 33.12.sp, 0.7.sp),
    headlineLarge = serif(29.sp, FontWeight.SemiBold, 41.76.sp, 0.7.sp),
    headlineMedium = serif(23.sp, FontWeight.SemiBold, 33.12.sp, 0.7.sp),
    headlineSmall = serif(19.sp, FontWeight.SemiBold, 27.36.sp, 0.7.sp),
    titleLarge = serif(24.sp, FontWeight.SemiBold, 34.56.sp, 0.sp),
    titleMedium = serif(17.sp, FontWeight.SemiBold, 24.48.sp, 0.7.sp),
    titleSmall = sans(14.sp, FontWeight.Medium, 22.4.sp, 0.sp),
    bodyLarge = serif(16.sp, FontWeight.Normal, 32.32.sp, 0.45.sp),
    bodyMedium = sans(14.sp, FontWeight.Normal, 22.4.sp, 0.sp),
    bodySmall = sans(13.sp, FontWeight.Normal, 20.8.sp, 0.sp),
    labelLarge = sans(15.sp, FontWeight.Medium, 21.sp, 1.sp),
    labelMedium = sans(13.sp, FontWeight.Normal, 18.sp, 0.sp),
    labelSmall = sans(10.sp, FontWeight.Medium, 14.sp, 2.5.sp),
)

/**
 * Named text styles for pieces that are more specific than a Material role:
 * wordmark, date block, primary actions and small captions.
 */
object InkType {
    val wordmark = serif(24.sp, FontWeight.SemiBold, 32.sp, 3.sp)

    val todayNumber = serif(51.sp, FontWeight.Normal, 49.98.sp, (-2).sp)
    val todayNumberNarrow = serif(43.sp, FontWeight.Normal, 42.14.sp, (-2).sp)
    val todayMeta = serif(13.sp, FontWeight.Normal, 21.45.sp, 2.sp)
    val todayMetaNarrow = serif(12.sp, FontWeight.Normal, 19.8.sp, 2.sp)

    val sectionHeading = serif(19.sp, FontWeight.SemiBold, 27.36.sp, 0.7.sp)
    val emptyBody = sans(14.sp, FontWeight.Normal, 22.4.sp, 0.sp)
    val buttonPrimary = sans(15.sp, FontWeight.Medium, 21.sp, 1.sp)
    val buttonSecondary = sans(15.sp, FontWeight.Medium, 21.sp, 1.sp)
    val chip = sans(13.sp, FontWeight.Normal, 15.sp, 0.sp)
    val tiny = sans(10.sp, FontWeight.Medium, 14.sp, 2.5.sp)
}
