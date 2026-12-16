package dev.localdiary.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Spacing and size tokens taken from the reference's layout rules. */
object InkDimens {
    /** Width below which the reference switches page padding from 23dp to 18dp. */
    val compactWidthBreakpoint = 363.dp

    /** Width below which the reference shrinks the date block. */
    val narrowWidthBreakpoint = 336.dp

    /** Height below which the reference shortens the home hero from 305dp to 253dp. */
    val compactHeightBreakpoint = 695.dp

    val contentPadding = 23.dp
    val contentPaddingNarrow = 18.dp

    @Composable
    fun pagePadding(): Dp {
        val width = LocalWindowInfo.current.containerSize.width
        return with(LocalDensity.current) {
            if (width.toDp() < compactWidthBreakpoint) contentPaddingNarrow else contentPadding
        }
    }

    val heroHeight = 305.dp
    val heroHeightCompact = 253.dp
    val heroHeaderHeight = 58.dp
    val heroDateTop = 65.dp
    val heroArtHeightFraction = 0.82f

    val sectionTopGap = 13.dp
    val sectionMinHeight = 43.dp
    val emptyVerticalPadding = 39.dp
    val emptyIconSize = 34.dp
    val emptyGap = 13.dp

    /** Minimum touch target required by A24; the visible glyph button may stay smaller. */
    val iconButton = 48.dp
    val toolsMinHeight = 57.dp
    val navHeight = 54.dp
    val writeButton = 53.dp
    val primaryButtonMinHeight = 49.dp
    val buttonHorizontalPadding = 20.dp
    val buttonIconSize = 20.dp

    val sectionPillRadius = 40.dp
    val bookCardRadius = 19.dp
    val sheetRadius = 24.dp
    val coverRadius = 9.dp
}

/** Corner radii. The reference uses --rad: 9px for controls and cards. */
object InkRadius {
    val seal = 2.dp
    val entryThumb = 3.dp
    val base = 9.dp
    val medium = 12.dp
    val bookCard = InkDimens.bookCardRadius
    val sheet = InkDimens.sheetRadius
    val pill = InkDimens.sectionPillRadius
}

val InkShapes = Shapes(
    extraSmall = RoundedCornerShape(InkRadius.seal),
    small = RoundedCornerShape(InkRadius.base),
    medium = RoundedCornerShape(InkRadius.medium),
    large = RoundedCornerShape(InkRadius.bookCard),
    extraLarge = RoundedCornerShape(InkRadius.sheet),
)
