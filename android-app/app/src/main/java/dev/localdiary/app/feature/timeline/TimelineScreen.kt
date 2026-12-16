package dev.localdiary.app.feature.timeline

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.localdiary.app.R
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.core.today
import dev.localdiary.app.ui.theme.DiaryTheme
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkDimens
import dev.localdiary.app.ui.theme.InkRadius
import dev.localdiary.app.ui.theme.InkType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch

/**
 * T01: the home screen only shows the empty-library guide.
 * Write and restore actions get wired to the real editor and restore flows in
 * later tasks; until then they acknowledge the tap locally.
 */
@Composable
fun TimelineScreen(
    clockProvider: ClockProvider,
    modifier: Modifier = Modifier,
    onOpenTurnLab: () -> Unit = {},
) {
    val today = remember(clockProvider) { clockProvider.today() }
    val colors = Ink.colors
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val pendingMessage = stringResource(R.string.home_pending_message)
    val onPendingAction: () -> Unit = {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(pendingMessage)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.systemBars),
    ) {
        val compactHeight = maxHeight < InkDimens.compactHeightBreakpoint
        val narrow = maxWidth < InkDimens.narrowWidthBreakpoint
        val compactPadding = maxWidth < InkDimens.compactWidthBreakpoint
        val horizontalPadding = if (compactPadding) {
            InkDimens.contentPaddingNarrow
        } else {
            InkDimens.contentPadding
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            HomeHero(
                today = today,
                compactHeight = compactHeight,
                narrow = narrow,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding),
            ) {
                Spacer(Modifier.height(InkDimens.sectionTopGap))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = InkDimens.sectionMinHeight),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = stringResource(R.string.home_empty_title),
                        style = InkType.sectionHeading,
                        color = colors.ink,
                    )
                }
                EmptyGuide(
                    onWriteFirst = onPendingAction,
                    onRestore = onPendingAction,
                    onOpenTurnLab = onOpenTurnLab,
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 12.dp, vertical = 16.dp),
        )
    }
}

@Composable
private fun HomeHero(
    today: LocalDate,
    compactHeight: Boolean,
    narrow: Boolean,
) {
    val colors = Ink.colors
    val heroHeight = if (compactHeight) {
        InkDimens.heroHeightCompact
    } else {
        InkDimens.heroHeight
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(heroHeight),
    ) {
        Image(
            painter = painterResource(R.drawable.shanxin_art),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(InkDimens.heroArtHeightFraction),
        )
        HeroWash(modifier = Modifier.matchParentSize())
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(InkDimens.heroHeaderHeight)
                .padding(start = InkDimens.contentPadding, end = 12.dp),
        ) {
            Wordmark(modifier = Modifier.align(Alignment.CenterStart))
        }
        TodayDate(
            today = today,
            narrow = narrow,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = InkDimens.contentPadding, top = InkDimens.heroDateTop),
        )
    }
}

/**
 * Reference: radial-gradient(ellipse 70% 43% at 15% 26%,
 * #faf8f1 8%, #faf8f19e 48%, transparent 80%),
 * linear-gradient(bg, transparent 44%, transparent 80%, bg).
 */
@Composable
private fun HeroWash(modifier: Modifier = Modifier) {
    val background = Ink.colors.background
    Canvas(modifier = modifier) {
        drawRect(
            brush = Brush.verticalGradient(
                0f to background,
                0.44f to Color.Transparent,
                0.80f to Color.Transparent,
                1f to background,
            ),
        )

        val center = Offset(size.width * 0.15f, size.height * 0.26f)
        val radiusX = size.width * 0.70f
        val radiusY = size.height * 0.43f
        if (radiusX > 0f && radiusY > 0f) {
            withTransform({
                scale(
                    scaleX = 1f,
                    scaleY = radiusY / radiusX,
                    pivot = center,
                )
            }) {
                drawCircle(
                    brush = Brush.radialGradient(
                        0.08f to background,
                        0.48f to background.copy(alpha = 0.62f),
                        0.80f to Color.Transparent,
                        center = center,
                        radius = radiusX,
                    ),
                    radius = radiusX,
                    center = center,
                )
            }
        }
    }
}

@Composable
private fun Wordmark(modifier: Modifier = Modifier) {
    val colors = Ink.colors
    Text(
        modifier = modifier,
        text = stringResource(R.string.brand_wordmark),
        style = InkType.wordmark,
        color = colors.ink,
    )
}

@Composable
private fun TodayDate(
    today: LocalDate,
    narrow: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = Ink.colors
    val weekdayChars = stringResource(R.string.weekday_chars)
    val weekday = weekdayChars[today.dayOfWeek.value - 1]
    val numberStyle = if (narrow) InkType.todayNumberNarrow else InkType.todayNumber
    val metaStyle = if (narrow) InkType.todayMetaNarrow else InkType.todayMeta
    val dividerHeight = if (narrow) 40.dp else 43.dp

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = today.dayOfMonth.toString().padStart(2, '0'),
            style = numberStyle,
            color = colors.ink,
            maxLines = 1,
        )
        Spacer(Modifier.width(13.dp))
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(dividerHeight)
                .background(colors.edge),
        )
        Spacer(Modifier.width(13.dp))
        Column {
            Text(
                text = stringResource(
                    R.string.home_date_month,
                    today.monthValue,
                    weekday,
                ),
                style = metaStyle,
                color = colors.ink,
                maxLines = 1,
            )
            Text(
                text = stringResource(R.string.home_date_year, today.year),
                style = metaStyle,
                color = colors.ink,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun EmptyGuide(
    onWriteFirst: () -> Unit,
    onRestore: () -> Unit,
    onOpenTurnLab: () -> Unit,
) {
    val colors = Ink.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = InkDimens.emptyVerticalPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_book),
            contentDescription = null,
            tint = colors.muted,
            modifier = Modifier.size(InkDimens.emptyIconSize),
        )
        Spacer(Modifier.height(InkDimens.emptyGap))
        Text(
            text = stringResource(R.string.home_empty_caption),
            style = InkType.emptyBody,
            color = colors.muted,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(InkDimens.emptyGap))
        InkButton(
            text = stringResource(R.string.home_empty_create),
            iconRes = R.drawable.ic_feather,
            containerColor = colors.primary,
            contentColor = colors.onPrimary,
            onClick = onWriteFirst,
        )
        Spacer(Modifier.height(10.dp))
        InkButton(
            text = stringResource(R.string.home_empty_restore),
            containerColor = colors.panel,
            contentColor = colors.ink,
            onClick = onRestore,
        )
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = onOpenTurnLab) {
            Text(
                text = "翻页试验（T03）",
                style = InkType.chip,
                color = colors.muted,
            )
        }
    }
}

@Composable
private fun InkButton(
    text: String,
    onClick: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    iconRes: Int? = null,
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = InkDimens.primaryButtonMinHeight),
        shape = RoundedCornerShape(InkRadius.base),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
        elevation = null,
        contentPadding = PaddingValues(horizontal = InkDimens.buttonHorizontalPadding),
    ) {
        if (iconRes != null) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                modifier = Modifier.size(InkDimens.buttonIconSize),
            )
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = text,
            style = InkType.buttonPrimary,
            maxLines = 1,
        )
    }
}

@Preview(
    name = "空首页 · 素记",
    widthDp = 402,
    heightDp = 840,
    showBackground = true,
    backgroundColor = 0xFFFAF8F1,
)
@Composable
private fun EmptyHomePreview() {
    DiaryTheme {
        TimelineScreen(
            clockProvider = object : ClockProvider {
                override fun now(): Instant = Instant.parse("2026-12-15T04:00:00Z")
                override fun zone(): ZoneId = ZoneId.of("Asia/Shanghai")
            },
        )
    }
}
