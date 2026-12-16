package dev.localdiary.app.feature.timeline

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.localdiary.app.BuildConfig
import kotlinx.coroutines.delay
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.localdiary.app.R
import dev.localdiary.app.ui.components.DiaryThumbnail
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.core.today
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.DiaryDates
import dev.localdiary.app.domain.EntryRules
import dev.localdiary.app.domain.model.EntrySummary
import dev.localdiary.app.ui.theme.DiaryTheme
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkDimens
import dev.localdiary.app.ui.theme.InkRadius
import dev.localdiary.app.ui.theme.InkType
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.launch

@Composable
fun TimelineRoute(
    repository: DiaryRepository,
    clockProvider: ClockProvider,
    onOpenEntry: (String) -> Unit,
    onWrite: () -> Unit,
    onOpenDrafts: () -> Unit,
    onOpenTurnLab: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: TimelineViewModel = viewModel(factory = TimelineViewModel.factory(repository))
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    TimelineScreen(
        state = state,
        clockProvider = clockProvider,
        onRetry = viewModel::refresh,
        onLoadMore = viewModel::loadMore,
        onOpenEntry = onOpenEntry,
        onWrite = onWrite,
        onOpenDrafts = onOpenDrafts,
        onOpenTurnLab = onOpenTurnLab,
        modifier = modifier,
    )
}

@Composable
fun TimelineScreen(
    state: TimelineUiState,
    clockProvider: ClockProvider,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit = {},
    onLoadMore: () -> Unit = {},
    onOpenEntry: (String) -> Unit = {},
    onWrite: () -> Unit = {},
    onOpenDrafts: () -> Unit = {},
    onOpenTurnLab: () -> Unit = {},
) {
    var today by remember(clockProvider) { mutableStateOf(clockProvider.today()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { today = clockProvider.today() }
    LaunchedEffect(clockProvider) {
        while (true) {
            val midnight = today.plusDays(1).atStartOfDay(clockProvider.zone()).toInstant()
            delay(java.time.Duration.between(clockProvider.now(), midnight).toMillis().coerceIn(1000, 60000))
            today = clockProvider.today()
        }
    }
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
    val listState = rememberLazyListState()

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

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 96.dp),
        ) {
            item(key = "hero") {
                HomeHero(
                    today = today,
                    compactHeight = compactHeight,
                    narrow = narrow,
                    onOpenDrafts = onOpenDrafts,
                )
            }
            when {
                state.error -> {
                    item(key = "error") {
                        TimelineErrorPanel(
                            onRetry = onRetry,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = horizontalPadding),
                        )
                    }
                }
                state.loading && state.items.isEmpty() -> {
                    item(key = "loading") {
                        TimelineLoadingPanel(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = horizontalPadding),
                        )
                    }
                }
                state.items.isEmpty() -> {
                    item(key = "empty") {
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
                                onWriteFirst = onWrite,
                                onRestore = onPendingAction,
                                onOpenTurnLab = onOpenTurnLab,
                            )
                        }
                    }
                }
                else -> {
                    itemsIndexed(
                        items = state.items,
                        key = { _, item -> item.id },
                    ) { index, entry ->
                        val previousMonth = state.items.getOrNull(index - 1)
                            ?.let { YearMonth.from(it.diaryDate) }
                        val month = YearMonth.from(entry.diaryDate)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = horizontalPadding),
                        ) {
                            if (month != previousMonth) {
                                Spacer(Modifier.height(InkDimens.sectionTopGap))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = InkDimens.sectionMinHeight),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.timeline_month_heading,
                                            month.year,
                                            month.monthValue,
                                        ),
                                        style = InkType.sectionHeading,
                                        color = colors.ink,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            EntryRow(
                                entry = entry,
                                onClick = { onOpenEntry(entry.id) },
                            )
                            HorizontalDivider(color = colors.edge)
                        }
                    }
                    item(key = "footer") {
                        TimelineFooter(
                            state = state,
                            onLoadMore = onLoadMore,
                        )
                    }
                }
            }
        }

        if (!state.loading && !state.error && state.items.isNotEmpty()) {
            Surface(
                onClick = onWrite,
                shape = CircleShape,
                color = colors.accent,
                contentColor = colors.onAccent,
                shadowElevation = 2.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(20.dp)
                    .size(53.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(R.drawable.ic_feather),
                        contentDescription = stringResource(R.string.timeline_write_content_description),
                        modifier = Modifier.size(24.dp),
                    )
                }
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
private fun TimelineLoadingPanel(modifier: Modifier = Modifier) {
    val colors = Ink.colors
    Column(
        modifier = modifier.padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(28.dp),
            color = colors.primary,
            strokeWidth = 2.dp,
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.timeline_loading),
            style = InkType.emptyBody,
            color = colors.muted,
        )
    }
}

@Composable
private fun TimelineErrorPanel(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ink.colors
    Column(
        modifier = modifier.padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.timeline_error),
            style = InkType.sectionHeading,
            color = colors.ink,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.timeline_error_caption),
            style = InkType.emptyBody,
            color = colors.muted,
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onRetry,
            shape = RoundedCornerShape(InkRadius.base),
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.primary,
                contentColor = colors.onPrimary,
            ),
            elevation = null,
        ) {
            Text(
                text = stringResource(R.string.action_retry),
                style = InkType.buttonPrimary,
            )
        }
    }
}

@Composable
private fun TimelineFooter(
    state: TimelineUiState,
    onLoadMore: () -> Unit,
) {
    val colors = Ink.colors
    if (state.refreshing) return
    if (state.loadMoreError) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 23.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.timeline_load_more_error),
                style = InkType.emptyBody,
                color = colors.muted,
            )
            TextButton(onClick = onLoadMore) {
                Text(
                    text = stringResource(R.string.action_retry),
                    style = InkType.buttonSecondary,
                    color = colors.accent,
                )
            }
        }
    } else if (!state.endReached) {
        LaunchedEffect(state.items.size) { onLoadMore() }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (state.loadingMore) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = colors.primary,
                    strokeWidth = 2.dp,
                )
            }
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.timeline_end),
                style = InkType.emptyBody,
                color = colors.muted,
            )
        }
    }
}

@Composable
private fun EntryRow(
    entry: EntrySummary,
    onClick: () -> Unit,
) {
    val colors = Ink.colors
    val weekdayChars = stringResource(R.string.weekday_chars)
    val weekday = weekdayChars[entry.diaryDate.dayOfWeek.value - 1]
    val displayTitle = EntryRules.displayTitle(entry.title, entry.preview)
    val preview = EntryRules.previewText(entry.preview)
    val mood = EntryRules.moodLabel(entry.mood)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 17.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .width(35.dp)
                .drawBehind {
                    val stroke = 1.dp.toPx()
                    drawLine(
                        color = colors.edge,
                        start = Offset(size.width - stroke / 2f, 0f),
                        end = Offset(size.width - stroke / 2f, size.height),
                        strokeWidth = stroke,
                    )
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = entry.diaryDate.dayOfMonth.toString().padStart(2, '0'),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 24.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.Normal,
                ),
                color = colors.ink,
                maxLines = 1,
            )
            Text(
                text = weekday.toString(),
                modifier = Modifier.padding(top = 5.dp),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.Normal,
                    letterSpacing = 0.sp,
                ),
                color = colors.muted,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 16.sp,
                    lineHeight = 23.sp,
                ),
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (preview.isNotEmpty() && preview != displayTitle) {
                Text(
                    text = preview,
                    modifier = Modifier.padding(top = 5.dp),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                    ),
                    color = colors.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = DiaryDates.formatMinute(entry.minute),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.sp,
                        lineHeight = 20.sp,
                    ),
                    color = colors.muted,
                )
                if (mood != null) {
                    Text(
                        text = " · $mood",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.sp,
                            lineHeight = 20.sp,
                        ),
                        color = colors.muted,
                    )
                }
                if (entry.favorite) {
                    Icon(
                        painter = painterResource(R.drawable.ic_heart),
                        contentDescription = stringResource(R.string.timeline_favorite),
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .size(14.dp),
                        tint = colors.accent,
                    )
                }
            }
        }
        entry.thumb?.let { DiaryThumbnail(it) }
    }
}

@Composable
private fun HomeHero(
    today: LocalDate,
    compactHeight: Boolean,
    narrow: Boolean,
    onOpenDrafts: () -> Unit,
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
            TextButton(
                onClick = onOpenDrafts,
                modifier = Modifier.align(Alignment.CenterEnd),
            ) {
                Text(
                    text = stringResource(R.string.home_drafts),
                    style = InkType.chip,
                    color = colors.muted,
                )
            }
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
        if (BuildConfig.DEBUG) TextButton(onClick = onOpenTurnLab) {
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
            state = TimelineUiState(loading = false, endReached = true),
            clockProvider = object : ClockProvider {
                override fun now(): Instant = Instant.parse("2026-12-15T04:00:00Z")
                override fun zone(): ZoneId = ZoneId.of("Asia/Shanghai")
            },
        )
    }
}
