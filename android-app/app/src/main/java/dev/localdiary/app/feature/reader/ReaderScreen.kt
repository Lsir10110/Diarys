package dev.localdiary.app.feature.reader

import android.content.Context
import android.provider.Settings
import android.view.MotionEvent
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.localdiary.app.R
import dev.localdiary.app.data.files.AssetStore
import dev.localdiary.app.data.reader.ReaderFontScale
import dev.localdiary.app.data.reader.ReaderPreferences
import dev.localdiary.app.data.reader.ReaderTurnSpeed
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.DiaryDates
import dev.localdiary.app.domain.EntryRules
import dev.localdiary.app.domain.model.BookChapterSummary
import dev.localdiary.app.domain.model.BookProgress
import dev.localdiary.app.domain.model.ReadingChapter
import dev.localdiary.app.feature.book.BookCover
import dev.localdiary.app.feature.book.bookCoverColor
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkDimens
import dev.localdiary.app.ui.theme.InkType
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun ReaderRoute(
    repository: DiaryRepository,
    bookId: String,
    initialOrdinal: Int?,
    preferences: ReaderPreferences,
    store: AssetStore?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: ReaderViewModel = viewModel(
        key = "reader-$bookId-${initialOrdinal ?: -1}",
        factory = ReaderViewModel.factory(repository, bookId, initialOrdinal),
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val fontScale by preferences.fontScale.collectAsStateWithLifecycle(initialValue = ReaderFontScale.NORMAL)
    val turnSpeed by preferences.turnSpeed.collectAsStateWithLifecycle(initialValue = ReaderTurnSpeed.NORMAL)
    val reduceMotion by preferences.reduceMotion.collectAsStateWithLifecycle(initialValue = false)
    val scope = rememberCoroutineScope()
    ReaderScreen(
        state = state,
        fontScale = fontScale,
        turnSpeed = turnSpeed,
        reduceMotionPreference = reduceMotion,
        store = store,
        onBack = onBack,
        onRetryLoad = vm::load,
        onEnterBook = vm::enterBook,
        onNextChapter = vm::nextChapter,
        onPrevChapter = vm::prevChapter,
        onPrevFromEnd = vm::prevFromEnd,
        onJumpToChapter = vm::jumpToChapter,
        onPageSettled = vm::onPageSettled,
        onLastPageSettled = vm::onLastPageSettled,
        onRetryChapter = vm::retryChapter,
        onOpenCover = vm::openCover,
        onCycleFontScale = {
            scope.launch { preferences.setFontScale(ReaderFontScale.next(fontScale)) }
        },
        onDismissProgressError = vm::dismissProgressError,
        onSaveBookmark = vm::saveBookmark,
        onClearBookmark = vm::clearBookmark,
        onDismissBookmarkNotice = vm::dismissBookmarkNotice,
        modifier = modifier,
    )
}

@Composable
internal fun ReaderScreen(
    state: ReaderUiState,
    fontScale: Float,
    store: AssetStore?,
    onBack: () -> Unit,
    onRetryLoad: () -> Unit,
    onEnterBook: () -> Unit,
    onNextChapter: (Int) -> Unit,
    onPrevChapter: (Int) -> Unit,
    onPrevFromEnd: () -> Unit,
    onJumpToChapter: (Int) -> Unit,
    onPageSettled: (BookProgress) -> Unit,
    onLastPageSettled: (BookProgress) -> Unit,
    onRetryChapter: () -> Unit,
    onOpenCover: () -> Unit,
    onCycleFontScale: () -> Unit,
    onDismissProgressError: () -> Unit,
    onSaveBookmark: (BookProgress) -> Unit,
    onClearBookmark: () -> Unit,
    onDismissBookmarkNotice: () -> Unit,
    modifier: Modifier = Modifier,
    turnSpeed: ReaderTurnSpeed = ReaderTurnSpeed.NORMAL,
    reduceMotionPreference: Boolean = false,
) {
    val colors = Ink.colors
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val snackbarHostState = remember { SnackbarHostState() }
    val progressFailedMessage = stringResource(R.string.reader_progress_failed)
    var toolbarVisible by rememberSaveable { mutableStateOf(true) }
    var showToc by rememberSaveable { mutableStateOf(false) }
    var expandedTitle by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val accessibilityManager = remember(context) {
        context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    var screenReaderEnabled by remember(accessibilityManager) {
        mutableStateOf(accessibilityManager?.isTouchExplorationEnabled == true)
    }
    var pendingBookmarkReplace by remember { mutableStateOf(false) }

    LaunchedEffect(state.progressFailed, progressFailedMessage) {
        if (state.progressFailed) {
            snackbarHostState.showSnackbar(progressFailedMessage)
            onDismissProgressError()
        }
    }
    val bookmarkMessage = when (state.bookmarkNotice) {
        BookmarkNotice.SAVED -> stringResource(R.string.reader_bookmark_saved)
        BookmarkNotice.REMOVED -> stringResource(R.string.reader_bookmark_removed)
        BookmarkNotice.FAILED -> stringResource(R.string.reader_bookmark_failed)
        null -> null
    }
    LaunchedEffect(state.bookmarkNotice, bookmarkMessage) {
        if (state.bookmarkNotice != null && bookmarkMessage != null) {
            snackbarHostState.showSnackbar(bookmarkMessage)
            onDismissBookmarkNotice()
        }
    }

    BoxWithConstraints(
        modifier.fillMaxSize().background(colors.reader).systemBarsPadding().testTag("reader"),
    ) {
        val toolbarHeight = 56.dp
        val bottomHeight = 48.dp
        val toolbarHeightPx = with(density) { toolbarHeight.toPx() }
        val bottomHeightPx = with(density) { bottomHeight.toPx() }
        val pageInsetPx = with(density) { 10.dp.toPx() }
        val verticalPageInsetPx = with(density) { 8.dp.toPx() }
        val pageLeftPx = pageInsetPx
        val pageRightPx = constraints.maxWidth - pageInsetPx
        val pageTopPx = toolbarHeightPx + verticalPageInsetPx
        val pageBottomPx = constraints.maxHeight - bottomHeightPx - verticalPageInsetPx
        val pageWidthPx = (pageRightPx - pageLeftPx).coerceAtLeast(1f)
        val pageHeightPx = (pageBottomPx - pageTopPx).coerceAtLeast(1f)
        val readerWidthPx = constraints.maxWidth.toFloat()
        val horizontalMarginDp = if (with(density) { pageWidthPx.toDp() } < 340.dp) 16.dp else 22.dp
        val horizontalMarginPx = with(density) { horizontalMarginDp.toPx() }
        val verticalMarginPx = with(density) { 24.dp.toPx() }
        val contentLeftPx = pageLeftPx + horizontalMarginPx
        val contentTopPx = pageTopPx + verticalMarginPx
        val contentRightPx = pageRightPx - horizontalMarginPx
        val contentBottomPx = pageBottomPx - verticalMarginPx
        val contentWidthPx = (contentRightPx - contentLeftPx).coerceAtLeast(1f).toInt()
        val contentHeightPx = (contentBottomPx - contentTopPx).coerceAtLeast(1f).toInt()
        val pageCornerPx = with(density) { 3.dp.toPx() }

        val titleStyle = TextStyle(
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.SemiBold,
            fontSize = (19f * fontScale).sp,
            lineHeight = (27.36f * fontScale).sp,
            letterSpacing = 0.7.sp,
            color = colors.print,
        )
        val dateStyle = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontSize = (12f * fontScale).sp,
            lineHeight = (18f * fontScale).sp,
            letterSpacing = 1.sp,
            color = colors.muted,
        )
        val bodyStyle = TextStyle(
            fontFamily = FontFamily.Serif,
            fontSize = (17f * fontScale).sp,
            lineHeight = (30.6f * fontScale).sp,
            color = colors.print,
        )
        val dateTitleGapPx = with(density) { 8.dp.toPx() }.roundToInt()
        val titleBodyGapPx = with(density) { 20.dp.toPx() }.roundToInt()
        val emptyLineHeightPx = with(density) { bodyStyle.lineHeight.toPx() }.roundToInt().coerceAtLeast(1)

        val chapter = state.chapter
        val layoutCache = remember(contentWidthPx, contentHeightPx, fontScale, density, measurer, colors) {
            ChapterLayoutCache(MAX_CHAPTER_LAYOUTS)
        }
        fun measureChapter(target: ReadingChapter): ReaderChapterLayout = buildChapterLayout(
            chapter = target,
            measurer = measurer,
            titleStyle = titleStyle,
            dateStyle = dateStyle,
            bodyStyle = bodyStyle,
            contentWidthPx = contentWidthPx,
            contentHeightPx = contentHeightPx,
            dateTitleGapPx = dateTitleGapPx,
            titleBodyGapPx = titleBodyGapPx,
            emptyLineHeightPx = emptyLineHeightPx,
        )
        val layout: ReaderChapterLayout? = chapter?.let { c -> layoutCache.getOrPut(c.id) { measureChapter(c) } }
        val previousLayout: ReaderChapterLayout? = state.previousChapter?.let { c ->
            layoutCache.getOrPut(c.id) { measureChapter(c) }
        }
        val nextLayout: ReaderChapterLayout? = state.nextChapter?.let { c ->
            layoutCache.getOrPut(c.id) { measureChapter(c) }
        }
        val pages = layout?.pages.orEmpty()
        val pageCount = pages.size
        val chapterOrdinal = chapter?.ordinal
        val firstOrdinal = state.chapters.firstOrNull()?.ordinal
        val lastOrdinal = state.chapters.lastOrNull()?.ordinal
        val chapterReady = state.place == ReaderPlace.CHAPTER &&
            chapter != null && layout != null && pageCount > 0 &&
            !state.chapterLoading && !state.chapterError
        val imageBlockHeightPx = ReaderContinuousRules.imageBlockHeightPx(contentWidthPx)
        val continuousMetrics = if (chapter != null && layout != null) {
            ReaderContinuousRules.buildMetrics(
                layout = layout,
                chapter = chapter,
                imageBlockHeightPx = imageBlockHeightPx,
                topPaddingPx = verticalMarginPx.roundToInt(),
            )
        } else {
            null
        }
        val continuousMode = ReaderContinuousRules.usesContinuous(
            contentHeightPx = contentHeightPx,
            lineHeightPx = emptyLineHeightPx,
            screenReaderEnabled = screenReaderEnabled,
        )
        val continuousScroll = remember(chapter?.id, state.navigationId) { ScrollState(0) }
        val chapterNumber = state.chapters.indexOfFirst { it.ordinal == chapterOrdinal } + 1

        val startChapterPage = remember(chapter?.id, layout, state.navigationId) {
            when {
                chapter == null || layout == null || layout.pages.isEmpty() -> 0
                state.preferLastPage -> layout.pages.lastIndex
                else -> ReaderPagination.resolvePage(layout.pages, chapter.body.length, state.anchor)
            }
        }
        val frameBudget = remember { TurnFrameBudget() }
        var turnMode by remember { mutableStateOf(TurnMode.FOLD) }
        var systemReducedMotion by remember { mutableStateOf(readAnimatorScale(context) == 0f) }
        val reducedMotion = reduceMotionPreference || systemReducedMotion
        val playback = remember(chapter?.id, layout, state.navigationId) {
            val ready = chapter != null && layout != null && layout.pages.isNotEmpty()
            TurnPlaybackState(
                initialPage = if (ready) ReaderTurnModel.initialVirtualIndex(startChapterPage, layout.pages.size) else 0,
                initialPageCount = if (ready) ReaderTurnModel.virtualCount(layout.pages.size) else 1,
                onFrameMs = { durationMs ->
                    if (frameBudget.onFrame(durationMs)) turnMode = TurnMode.FLAT
                },
            )
        }
        val gestureTracker = remember(touchSlop) { TurnGestureTracker(touchSlop) }
        val lastTap = remember { FloatArray(2) }

        val confirmedVirtual by remember(playback) { derivedStateOf { playback.state.page } }
        val confirmedPageIndex = (confirmedVirtual - 1).coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        val currentContinuousAnchor by remember(continuousMode, chapterReady, continuousMetrics) {
            derivedStateOf {
                if (continuousMode && chapterReady && continuousMetrics != null) {
                    ReaderContinuousRules.anchorAt(continuousMetrics, continuousScroll.value)
                } else {
                    null
                }
            }
        }
        val currentAnchor = currentContinuousAnchor ?: pages.getOrNull(confirmedPageIndex)?.anchor
        val bookmarkOnCurrentPage = when {
            state.bookmark == null || chapter == null || layout == null -> false
            continuousMode && chapterReady && currentContinuousAnchor != null ->
                state.bookmark.ordinal == chapter.ordinal && state.bookmark == currentContinuousAnchor
            else -> ReaderPagination.bookmarkOnPage(
                pages = pages,
                bodyLength = chapter.body.length,
                bookmark = state.bookmark,
                chapterOrdinal = chapter.ordinal,
                pageIndex = confirmedPageIndex,
            )
        }

        val clothColor = state.book?.let { bookCoverColor(it.cover) } ?: colors.book
        val untitled = stringResource(R.string.book_untitled)
        val coverVisual = remember(state.book?.title, clothColor, pageWidthPx, density, measurer, colors, untitled) {
            state.book?.let { book ->
                val coverWidth = pageWidthPx * 0.36f
                val coverHeight = coverWidth * 212f / 150f
                val titleWidth = (coverWidth - with(density) { 24.dp.toPx() }).toInt().coerceAtLeast(1)
                val titleLayout = measurer.measure(
                    text = AnnotatedString(book.title.trim().ifEmpty { untitled }),
                    style = TextStyle(
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        lineHeight = 21.sp,
                        color = colors.onPrimary,
                    ),
                    overflow = TextOverflow.Ellipsis,
                    softWrap = true,
                    maxLines = 4,
                    constraints = Constraints(maxWidth = titleWidth),
                )
                TurnPageVisual.Cover(titleLayout, clothColor, coverWidth, coverHeight)
            }
        }
        val endTitleText = stringResource(R.string.reader_end)
        val endCaptionText = stringResource(R.string.reader_end_caption)
        val endVisual = remember(endTitleText, endCaptionText, state.book?.title, contentWidthPx, colors, measurer) {
            val titleLayout = measurer.measure(
                AnnotatedString(endTitleText),
                TextStyle(
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 19.sp,
                    lineHeight = 27.36.sp,
                    letterSpacing = 0.7.sp,
                    color = colors.ink,
                ),
            )
            val bodyTextStyle = TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontSize = 14.sp,
                lineHeight = 22.4.sp,
                color = colors.muted,
            )
            val captionLayout = measurer.measure(
                AnnotatedString(endCaptionText),
                bodyTextStyle,
                constraints = Constraints(maxWidth = contentWidthPx),
            )
            val bookTitle = state.book?.title?.takeIf { it.isNotBlank() }?.let { title ->
                measurer.measure(
                    AnnotatedString(title),
                    bodyTextStyle,
                    overflow = TextOverflow.Ellipsis,
                    softWrap = true,
                    maxLines = 2,
                    constraints = Constraints(maxWidth = contentWidthPx),
                )
            }
            TurnPageVisual.End(titleLayout, bookTitle, captionLayout)
        }

        fun previousVisual(): TurnPageVisual? = when {
            chapter == null || layout == null || pageCount == 0 -> null
            chapterOrdinal == firstOrdinal -> coverVisual
            state.previousChapter != null && previousLayout != null && previousLayout.pages.isNotEmpty() ->
                TurnPageVisual.Chapter(state.previousChapter, previousLayout, previousLayout.pages.lastIndex)
            else -> null
        }

        fun nextVisual(): TurnPageVisual? = when {
            chapter == null || layout == null || pageCount == 0 -> null
            chapterOrdinal == lastOrdinal -> endVisual
            state.nextChapter != null && nextLayout != null && nextLayout.pages.isNotEmpty() ->
                TurnPageVisual.Chapter(state.nextChapter, nextLayout, 0)
            else -> null
        }

        fun visualAt(index: Int): TurnPageVisual = when {
            chapter == null || layout == null || pageCount == 0 -> TurnPageVisual.Blank
            index <= 0 -> previousVisual() ?: TurnPageVisual.Blank
            index >= pageCount + 1 -> nextVisual() ?: TurnPageVisual.Blank
            else -> TurnPageVisual.Chapter(chapter, layout, index - 1)
        }

        // Images are decoded only outside active drags: the visible page, the
        // pages a drag could reveal, and the paper beyond both chapter edges.
        val requiredImages: Map<ReaderImageKey, String> = remember(
            chapterReady,
            confirmedVirtual,
            continuousMode,
            chapter,
            layout,
            previousLayout,
            nextLayout,
            state.previousChapter,
            state.nextChapter,
            coverVisual,
            endVisual,
        ) {
            val map = LinkedHashMap<ReaderImageKey, String>()
            fun collect(visual: TurnPageVisual) {
                if (visual !is TurnPageVisual.Chapter) return
                val page = visual.layout.pages.getOrNull(visual.pageIndex) ?: return
                if (page.kind != ReaderPageKind.IMAGE) return
                val index = page.imageIndex ?: return
                val hash = visual.chapter.images.getOrNull(index) ?: return
                map[ReaderImageKey(visual.chapter.id, index)] = hash
            }
            if (continuousMode && chapter != null && layout != null) {
                chapter.images.forEachIndexed { index, hash ->
                    map[ReaderImageKey(chapter.id, index)] = hash
                }
            } else if (chapterReady) {
                collect(visualAt(confirmedVirtual))
                collect(visualAt(confirmedVirtual - 1))
                collect(visualAt(confirmedVirtual + 1))
                collect(visualAt(0))
                collect(visualAt(pageCount + 1))
            }
            map
        }
        val imageEdge = maxOf(contentWidthPx, contentHeightPx)
        var images by remember { mutableStateOf<Map<ReaderImageKey, ImageBitmap?>>(emptyMap()) }
        LaunchedEffect(requiredImages, store, imageEdge) {
            var current = images.filterKeys { it in requiredImages }
            for ((key, hash) in requiredImages) {
                if (current.containsKey(key)) continue
                val bitmap = try {
                    store?.load(hash, imageEdge, false)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                current = current + (key to bitmap?.asImageBitmap())
                images = current
            }
            if (images != current) images = current
        }

        val missingTitle = stringResource(R.string.reader_image_missing)
        val missingHint = stringResource(R.string.reader_image_missing_hint)
        val imageLoadingText = stringResource(R.string.reader_image_loading)
        val placeholderTitleLayout = remember(missingTitle, colors, measurer) {
            measurer.measure(
                AnnotatedString(missingTitle),
                TextStyle(
                    fontFamily = FontFamily.SansSerif,
                    fontSize = 17.sp,
                    lineHeight = 26.sp,
                    color = colors.muted,
                ),
            )
        }
        val placeholderHintLayout = remember(missingHint, colors, measurer, contentWidthPx) {
            measurer.measure(
                AnnotatedString(missingHint),
                TextStyle(
                    fontFamily = FontFamily.SansSerif,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                    color = colors.muted,
                ),
                constraints = Constraints(maxWidth = contentWidthPx),
            )
        }
        val hintGapPx = with(density) { 6.dp.toPx() }
        val grainBitmap = ImageBitmap.imageResource(R.drawable.paper_grain)
        val grainBrush: ShaderBrush? = remember(grainBitmap) {
            ShaderBrush(ImageShader(grainBitmap, TileMode.Repeated, TileMode.Repeated))
        }
        val geometry = ReaderPageGeometry(
            pageLeft = pageLeftPx,
            pageTop = pageTopPx,
            pageWidth = pageWidthPx,
            pageHeight = pageHeightPx,
            contentLeft = contentLeftPx,
            contentTop = contentTopPx,
            contentRight = contentRightPx,
            contentBottom = contentBottomPx,
            cornerRadius = pageCornerPx,
        )
        val drawSpec = remember(geometry, colors, placeholderTitleLayout, placeholderHintLayout, hintGapPx, grainBrush) {
            ReaderPageDrawSpec(
                geometry = geometry,
                colors = colors,
                placeholderTitle = placeholderTitleLayout,
                placeholderHint = placeholderHintLayout,
                hintGapPx = hintGapPx,
                grainBrush = grainBrush,
            )
        }

        val currentImagePage = pages.getOrNull(confirmedPageIndex)
        val currentImageIndex = currentImagePage?.imageIndex
        val imageDescription: String? = if (
            chapterReady &&
            currentImagePage?.kind == ReaderPageKind.IMAGE && currentImageIndex != null
        ) {
            val key = ReaderImageKey(chapter.id, currentImageIndex)
            when {
                images[key] != null -> stringResource(R.string.reader_image_page, currentImageIndex + 1)
                images.containsKey(key) -> missingTitle + "，" + missingHint
                else -> imageLoadingText
            }
        } else {
            null
        }
        val pageSemantics = if (chapterReady) {
            stringResource(R.string.reader_page_semantics, chapterNumber.coerceAtLeast(1), confirmedPageIndex + 1, pageCount)
        } else {
            ""
        }

        fun requestTurn(direction: TurnDirection) {
            when (state.place) {
                ReaderPlace.COVER -> {
                    if (direction == TurnDirection.NEXT && !state.loading && !state.missing && !state.error) {
                        onEnterBook()
                    }
                }
                ReaderPlace.END -> {
                    if (direction == TurnDirection.PREVIOUS) onPrevFromEnd()
                }
                ReaderPlace.CHAPTER -> {
                    if (!chapterReady) return
                    if (continuousMode) {
                        if (direction == TurnDirection.NEXT) {
                            onNextChapter(chapter.ordinal)
                        } else {
                            onPrevChapter(chapter.ordinal)
                        }
                        return
                    }
                    val current = playback.state
                    if (current.settling || current.direction != null) return
                    playback.tapTurn(direction, reducedMotion, turnSpeed.tempo, scope)
                }
            }
        }

        fun onBookmarkClick() {
            if (!chapterReady) return
            val anchor = currentAnchor ?: return
            when {
                state.bookmark == null -> onSaveBookmark(anchor)
                bookmarkOnCurrentPage -> onClearBookmark()
                else -> pendingBookmarkReplace = true
            }
        }

        DisposableEffect(lifecycleOwner, playback, gestureTracker) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> {
                        systemReducedMotion = readAnimatorScale(context) == 0f
                        screenReaderEnabled = accessibilityManager?.isTouchExplorationEnabled == true
                    }
                    Lifecycle.Event.ON_STOP -> {
                        gestureTracker.cancel { playback.cancelGesture() }
                        playback.cancelAnimation()
                    }
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                gestureTracker.cancel { playback.cancelGesture() }
                playback.cancelAnimation()
            }
        }

        // A commit is detected only when an animation settles; the initial
        // page or a bounce back to the same page never writes PROGRESS.
        LaunchedEffect(playback, chapter?.id, layout, chapterReady, continuousMode) {
            if (!chapterReady || continuousMode) return@LaunchedEffect
            var lastConfirmed = playback.state.page
            snapshotFlow { playback.state }.collect { turn ->
                if (turn.direction != null || turn.settling) return@collect
                if (turn.page == lastConfirmed) return@collect
                lastConfirmed = turn.page
                when {
                    turn.page <= 0 -> onPrevChapter(chapter.ordinal)
                    turn.page >= pageCount + 1 -> onNextChapter(chapter.ordinal)
                    else -> pages.getOrNull(turn.page - 1)?.let { onPageSettled(it.anchor) }
                }
            }
        }

        LaunchedEffect(state.place, chapter?.id, layout, chapterReady, state.preferLastPage) {
            if (!continuousMode && state.place == ReaderPlace.CHAPTER && state.preferLastPage && chapterReady) {
                onLastPageSettled(layout.pages.last().anchor)
            }
        }

        LaunchedEffect(chapter?.id, layout, state.navigationId, continuousMode) {
            if (!continuousMode || !chapterReady || continuousMetrics == null) {
                return@LaunchedEffect
            }
            val toLast = state.preferLastPage
            val desired = if (toLast) {
                Int.MAX_VALUE
            } else {
                ReaderContinuousRules.scrollYForAnchor(continuousMetrics, state.anchor)
            }
            var waited = 0
            while (waited < 8 && if (toLast) continuousScroll.maxValue <= 0 else continuousScroll.maxValue < desired) {
                withFrameNanos { }
                waited++
            }
            val target = if (toLast) continuousScroll.maxValue else desired.coerceAtMost(continuousScroll.maxValue)
            continuousScroll.scrollTo(target)
            var lastWritten = ReaderContinuousRules.anchorAt(continuousMetrics, continuousScroll.value)
            if (toLast) onPageSettled(lastWritten)
            snapshotFlow { continuousScroll.value to continuousScroll.isScrollInProgress }
                .collect { (value, scrolling) ->
                    if (scrolling) return@collect
                    val anchor = ReaderContinuousRules.anchorAt(continuousMetrics, value)
                    if (anchor != lastWritten) {
                        lastWritten = anchor
                        onPageSettled(anchor)
                    }
                }
        }

        Canvas(Modifier.fillMaxSize()) {
            val turn = playback.state
            if (chapterReady && !continuousMode) {
                val viewDirection = turn.direction
                val targetVisual = viewDirection?.let { direction ->
                    val targetIndex = (turn.page + direction.step).coerceIn(0, pageCount + 1)
                    visualAt(targetIndex)
                }
                drawReaderTurnScene(
                    current = visualAt(turn.page),
                    target = targetVisual,
                    direction = viewDirection,
                    progress = turn.progress,
                    mode = turnMode,
                    images = images,
                    spec = drawSpec,
                )
            } else {
                drawPaper(drawSpec)
            }
        }

        if (chapterReady && continuousMode && continuousMetrics != null) {
            ReaderContinuousChapter(
                chapter = chapter,
                layout = layout,
                scrollState = continuousScroll,
                metrics = continuousMetrics,
                titleStyle = titleStyle,
                dateStyle = dateStyle,
                bodyStyle = bodyStyle,
                dateTitleGapPx = dateTitleGapPx,
                titleBodyGapPx = titleBodyGapPx,
                horizontalMarginDp = horizontalMarginDp,
                verticalMarginDp = 24.dp,
                imageBlockHeightPx = imageBlockHeightPx,
                images = images,
                pageLeftPx = pageLeftPx,
                pageTopPx = pageTopPx,
                pageWidthPx = pageWidthPx,
                pageHeightPx = pageHeightPx,
                density = density,
                onTitleClick = if (layout.titleOverflow) {
                    { expandedTitle = layout.titleText }
                } else {
                    null
                },
            )
        }

        if (chapterReady && !continuousMode) {
            Box(
                Modifier.fillMaxSize()
                    .semantics { contentDescription = imageDescription ?: pageSemantics }
                    .pointerInteropFilter { event ->
                        val atBoundary: (TurnDirection) -> Boolean = { direction -> playback.atBoundary(direction) }
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                gestureTracker.onDown(event.x, event.y)
                                true
                            }
                            MotionEvent.ACTION_POINTER_DOWN -> {
                                gestureTracker.cancel { playback.cancelGesture() }
                                true
                            }
                            MotionEvent.ACTION_MOVE -> gestureTracker.onMove(
                                x = event.x,
                                y = event.y,
                                eventTimeMs = event.eventTime,
                                pointerCount = event.pointerCount,
                                widthPx = readerWidthPx,
                                atBoundary = atBoundary,
                                onBegin = { playback.beginDrag(it) },
                                onUpdate = { playback.updateDrag(it) },
                                onCancel = { playback.cancelGesture() },
                            )
                            MotionEvent.ACTION_UP -> {
                                lastTap[0] = event.x
                                lastTap[1] = event.y
                                gestureTracker.onUp(
                                    x = event.x,
                                    y = event.y,
                                    eventTimeMs = event.eventTime,
                                    pointerCount = event.pointerCount,
                                    widthPx = readerWidthPx,
                                    density = density.density,
                                    atBoundary = atBoundary,
                                    onRelease = { outcome, velocityDpPerSec ->
                                        val flingTempo = if (velocityDpPerSec >= TurnRules.FLING_VELOCITY_DP_PER_SEC) {
                                            TurnRules.LIGHT_TEMPO
                                        } else {
                                            1f
                                        }
                                        val tempo = turnSpeed.tempo * flingTempo
                                        playback.releaseDrag(outcome, reducedMotion, tempo, scope)
                                    },
                                    onTap = { zone ->
                                        val pageIndex = (playback.state.page - 1).coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                                        val titleHit = pageIndex == 0 && layout.titleOverflow &&
                                            lastTap[0] - contentLeftPx in layout.titleBounds.left..layout.titleBounds.right &&
                                            lastTap[1] - contentTopPx in layout.titleBounds.top..layout.titleBounds.bottom
                                        when {
                                            titleHit -> expandedTitle = layout.titleText
                                            zone == TapZone.MIDDLE -> toolbarVisible = !toolbarVisible
                                            zone == TapZone.LEFT -> requestTurn(TurnDirection.PREVIOUS)
                                            else -> requestTurn(TurnDirection.NEXT)
                                        }
                                    },
                                    onCancel = { playback.cancelGesture() },
                                )
                            }
                            MotionEvent.ACTION_CANCEL -> {
                                gestureTracker.cancel { playback.cancelGesture() }
                                true
                            }
                            MotionEvent.ACTION_POINTER_UP -> {
                                gestureTracker.cancel { playback.cancelGesture() }
                                true
                            }
                            else -> false
                        }
                    },
            )
        } else if (!chapterReady) {
            Box(
                Modifier.fillMaxSize().pointerInput(
                    state.place,
                    state.navigationId,
                    state.loading,
                    state.missing,
                    state.error,
                    state.chapterLoading,
                    state.chapterError,
                    chapter?.id,
                ) {
                    detectTapGestures { position ->
                        val width = size.width.toFloat()
                        when (state.place) {
                            ReaderPlace.CHAPTER -> toolbarVisible = !toolbarVisible
                            ReaderPlace.COVER -> when {
                                !state.loading && !state.missing && !state.error && position.x > width * 0.7f ->
                                    onEnterBook()
                                position.x >= width * 0.3f -> toolbarVisible = !toolbarVisible
                            }
                            ReaderPlace.END -> when {
                                position.x < width * 0.3f -> onPrevFromEnd()
                                position.x >= width * 0.3f && position.x <= width * 0.7f ->
                                    toolbarVisible = !toolbarVisible
                            }
                        }
                    }
                },
            )
        }

        when {
            state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = colors.primary)
            }
            state.missing -> ReaderMessage(
                title = stringResource(R.string.book_missing_title),
                caption = stringResource(R.string.book_missing_caption),
                modifier = Modifier.fillMaxSize(),
            )
            state.error -> ReaderMessage(
                title = stringResource(R.string.reader_load_error),
                caption = null,
                actionLabel = stringResource(R.string.action_retry),
                onAction = onRetryLoad,
                modifier = Modifier.fillMaxSize(),
            )
            state.place == ReaderPlace.COVER -> ReaderCoverPage(
                state = state,
                pageLeftPx = pageLeftPx,
                pageTopPx = pageTopPx,
                pageWidthPx = pageWidthPx,
                pageHeightPx = pageHeightPx,
                density = density,
                onEnterBook = onEnterBook,
            )
            state.place == ReaderPlace.END -> ReaderEndPage(
                bookTitle = state.book?.title,
                pageLeftPx = pageLeftPx,
                pageTopPx = pageTopPx,
                pageWidthPx = pageWidthPx,
                pageHeightPx = pageHeightPx,
                density = density,
                onBack = onBack,
                onOpenCover = onOpenCover,
            )
            state.chapterLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = colors.primary)
            }
            state.chapterError -> ReaderMessage(
                title = stringResource(R.string.reader_chapter_error),
                caption = null,
                actionLabel = stringResource(R.string.action_retry),
                onAction = onRetryChapter,
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (toolbarVisible) {
            val bookmarkLabel = when {
                state.bookmark == null -> stringResource(R.string.reader_bookmark)
                bookmarkOnCurrentPage -> stringResource(R.string.reader_bookmark_remove)
                else -> stringResource(R.string.reader_bookmark_replace)
            }
            ReaderToolbar(
                title = state.book?.title.orEmpty(),
                fontScale = fontScale,
                bookmarkLabel = bookmarkLabel,
                bookmarkEnabled = chapterReady && currentAnchor != null,
                onBack = onBack,
                onOpenToc = { showToc = true },
                onBookmark = { onBookmarkClick() },
                onCycleFontScale = onCycleFontScale,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }

        val progressText = when {
            state.place == ReaderPlace.CHAPTER && chapter != null && layout != null ->
                if (continuousMode) {
                    stringResource(
                        R.string.reader_progress_continuous,
                        chapterNumber.coerceAtLeast(1),
                        state.chapters.size,
                    )
                } else {
                    stringResource(
                        R.string.reader_progress,
                        chapterNumber.coerceAtLeast(1),
                        state.chapters.size,
                        confirmedPageIndex + 1,
                        pageCount,
                    )
                }
            state.place == ReaderPlace.COVER -> stringResource(R.string.reader_cover_label)
            state.place == ReaderPlace.END -> stringResource(R.string.reader_end)
            else -> ""
        }
        val canPrev = !state.loading && !state.missing && !state.error &&
            (state.place == ReaderPlace.END || chapterReady)
        val canNext = !state.loading && !state.missing && !state.error &&
            (state.place == ReaderPlace.COVER || chapterReady)

        ReaderBottomBar(
            progressText = progressText,
            prevLabel = stringResource(
                if (continuousMode && state.place == ReaderPlace.CHAPTER) R.string.reader_prev_chapter else R.string.reader_prev_page,
            ),
            nextLabel = stringResource(
                if (continuousMode && state.place == ReaderPlace.CHAPTER) R.string.reader_next_chapter else R.string.reader_next_page,
            ),
            canPrev = canPrev,
            canNext = canNext,
            onPrev = { requestTurn(TurnDirection.PREVIOUS) },
            onNext = { requestTurn(TurnDirection.NEXT) },
            modifier = Modifier.align(Alignment.BottomCenter),
        )

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottomHeight + 8.dp)
                .testTag("reader_snackbar"),
        )

        if (showToc && state.chapters.isNotEmpty()) {
            ReaderTocDialog(
                chapters = state.chapters,
                currentOrdinal = if (state.place == ReaderPlace.CHAPTER) chapter?.ordinal ?: state.chapterOrdinal else null,
                onDismiss = { showToc = false },
                onSelect = { ordinal ->
                    showToc = false
                    onJumpToChapter(ordinal)
                },
            )
        }

        expandedTitle?.let { title ->
            AlertDialog(
                onDismissRequest = { expandedTitle = null },
                containerColor = colors.background,
                title = { Text(stringResource(R.string.reader_title_dialog_title), style = InkType.sectionHeading) },
                text = {
                    Text(
                        title,
                        style = InkType.emptyBody,
                        color = colors.ink,
                        modifier = Modifier.heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState())
                            .testTag("reader_title_dialog"),
                    )
                },
                confirmButton = {
                    TextButton(onClick = { expandedTitle = null }) {
                        Text(stringResource(R.string.reader_title_dialog_close), color = colors.primary)
                    }
                },
            )
        }

        if (pendingBookmarkReplace) {
            AlertDialog(
                onDismissRequest = { pendingBookmarkReplace = false },
                modifier = Modifier.testTag("reader_bookmark_replace_dialog"),
                containerColor = colors.background,
                title = {
                    Text(stringResource(R.string.reader_bookmark_replace_title), style = InkType.sectionHeading)
                },
                text = {
                    Text(
                        stringResource(R.string.reader_bookmark_replace_message),
                        style = InkType.emptyBody,
                        color = colors.ink,
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            pendingBookmarkReplace = false
                            currentAnchor?.let(onSaveBookmark)
                        },
                        modifier = Modifier.testTag("reader_bookmark_replace_confirm"),
                    ) {
                        Text(stringResource(R.string.reader_bookmark_replace_confirm), color = colors.primary)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { pendingBookmarkReplace = false },
                        modifier = Modifier.testTag("reader_bookmark_replace_cancel"),
                    ) {
                        Text(stringResource(R.string.reader_bookmark_replace_cancel), color = colors.primary)
                    }
                },
            )
        }
    }
}

private const val MAX_CHAPTER_LAYOUTS = 3

private fun readAnimatorScale(context: Context): Float =
    runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }.getOrDefault(1f)

@Composable
private fun ReaderCoverPage(
    state: ReaderUiState,
    pageLeftPx: Float,
    pageTopPx: Float,
    pageWidthPx: Float,
    pageHeightPx: Float,
    density: Density,
    onEnterBook: () -> Unit,
) {
    val book = state.book ?: return
    val colors = Ink.colors
    Column(
        Modifier.offset { IntOffset(pageLeftPx.roundToInt(), pageTopPx.roundToInt()) }
            .width(with(density) { pageWidthPx.toDp() })
            .height(with(density) { pageHeightPx.toDp() })
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BookCover(book.title, book.cover, Modifier.width(150.dp).height(212.dp))
        Spacer(Modifier.height(18.dp))
        Text(
            book.title,
            style = InkType.wordmark,
            color = colors.ink,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = onEnterBook,
            modifier = Modifier.heightIn(min = 48.dp).testTag("reader_start"),
        ) {
            Text(
                stringResource(
                    if (state.savedProgress != null) R.string.reader_cover_continue else R.string.reader_cover_start,
                ),
                style = InkType.buttonPrimary,
            )
        }
        val saved = state.savedProgress
        if (saved != null) {
            val index = state.chapters.indexOfFirst { it.ordinal == saved.ordinal }
            if (index >= 0) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.book_progress_line, index + 1),
                    style = InkType.chip,
                    color = colors.muted,
                )
            }
        }
    }
}

@Composable
private fun ReaderEndPage(
    bookTitle: String?,
    pageLeftPx: Float,
    pageTopPx: Float,
    pageWidthPx: Float,
    pageHeightPx: Float,
    density: Density,
    onBack: () -> Unit,
    onOpenCover: () -> Unit,
) {
    val colors = Ink.colors
    Column(
        Modifier.offset { IntOffset(pageLeftPx.roundToInt(), pageTopPx.roundToInt()) }
            .width(with(density) { pageWidthPx.toDp() })
            .height(with(density) { pageHeightPx.toDp() })
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(stringResource(R.string.reader_end), style = InkType.sectionHeading, color = colors.ink)
        if (!bookTitle.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                bookTitle,
                style = InkType.emptyBody,
                color = colors.muted,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.reader_end_caption),
            style = InkType.emptyBody,
            color = colors.muted,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onBack,
            modifier = Modifier.heightIn(min = 48.dp).testTag("reader_end_back"),
        ) {
            Text(stringResource(R.string.reader_end_back), style = InkType.buttonPrimary)
        }
        Spacer(Modifier.height(4.dp))
        TextButton(
            onClick = onOpenCover,
            modifier = Modifier.heightIn(min = 48.dp).testTag("reader_end_again"),
        ) {
            Text(stringResource(R.string.reader_end_again), style = InkType.chip, color = colors.primary)
        }
    }
}

@Composable
private fun ReaderMessage(
    title: String,
    caption: String?,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = Ink.colors
    Column(
        modifier.padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = InkType.sectionHeading, color = colors.ink, textAlign = TextAlign.Center)
        if (caption != null) {
            Spacer(Modifier.height(10.dp))
            Text(caption, style = InkType.emptyBody, color = colors.muted, textAlign = TextAlign.Center)
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(12.dp))
            TextButton(onClick = onAction) {
                Text(actionLabel, style = InkType.chip, color = colors.primary)
            }
        }
    }
}

@Composable
private fun ReaderContinuousChapter(
    chapter: ReadingChapter,
    layout: ReaderChapterLayout,
    scrollState: ScrollState,
    metrics: ReaderContinuousMetrics,
    titleStyle: TextStyle,
    dateStyle: TextStyle,
    bodyStyle: TextStyle,
    dateTitleGapPx: Int,
    titleBodyGapPx: Int,
    horizontalMarginDp: Dp,
    verticalMarginDp: Dp,
    imageBlockHeightPx: Int,
    images: Map<ReaderImageKey, ImageBitmap?>,
    pageLeftPx: Float,
    pageTopPx: Float,
    pageWidthPx: Float,
    pageHeightPx: Float,
    density: Density,
    onTitleClick: (() -> Unit)?,
) {
    val colors = Ink.colors
    val ranges = remember(chapter) { chapter.flow().ranges }
    val missingTitle = stringResource(R.string.reader_image_missing)
    val missingHint = stringResource(R.string.reader_image_missing_hint)
    val loadingText = stringResource(R.string.reader_image_loading)
    Box(
        Modifier.offset { IntOffset(pageLeftPx.roundToInt(), pageTopPx.roundToInt()) }
            .width(with(density) { pageWidthPx.toDp() })
            .height(with(density) { pageHeightPx.toDp() })
            .background(colors.paper)
            .testTag("reader_continuous"),
    ) {
        SelectionContainer {
            Column(
                Modifier.fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(horizontal = horizontalMarginDp, vertical = verticalMarginDp),
            ) {
                Text(
                    DiaryDates.formatDate(chapter.diaryDate) + " · " + DiaryDates.formatMinute(chapter.minute),
                    style = dateStyle,
                )
                Spacer(Modifier.height(with(density) { dateTitleGapPx.toDp() }))
                Text(
                    layout.titleText,
                    style = titleStyle,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (onTitleClick != null) Modifier.clickable(onClick = onTitleClick) else Modifier,
                )
                Spacer(Modifier.height(with(density) { titleBodyGapPx.toDp() }))
                var nextImage = 0
                for (lineIndex in 0..ranges.size) {
                    while (metrics.imageBeforeLine.getOrNull(nextImage) == lineIndex) {
                        val index = nextImage++
                        val key = ReaderImageKey(chapter.id, index)
                        val bitmap = images[key]
                        val caption = chapter.placements.getOrNull(index)?.caption.orEmpty()
                        Column(Modifier.height(with(density) { imageBlockHeightPx.toDp() }),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier.fillMaxWidth()
                                    .weight(1f)
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                when {
                                    bitmap != null -> Image(
                                        bitmap = bitmap,
                                        contentDescription = stringResource(R.string.reader_image_page, index + 1),
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    images.containsKey(key) -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(missingTitle, style = InkType.emptyBody, color = colors.muted)
                                        Text(
                                            missingHint,
                                            style = InkType.chip,
                                            color = colors.muted,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                    else -> Text(loadingText, style = InkType.chip, color = colors.muted)
                                }
                            }
                            if (caption.isNotEmpty()) Text(caption, style = dateStyle, maxLines = 2,
                                overflow = TextOverflow.Ellipsis)
                        }
                    }
                    val (start, end) = ranges.getOrNull(lineIndex) ?: break
                    if (start == end) {
                        val heightPx = metrics.lines.getOrNull(lineIndex)?.heights?.sum() ?: 1
                        Spacer(Modifier.height(with(density) { heightPx.toDp() }))
                    } else {
                        Text(
                            chapter.body.substring(start, end),
                            style = bodyStyle,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderToolbar(
    title: String,
    fontScale: Float,
    bookmarkLabel: String,
    bookmarkEnabled: Boolean,
    onBack: () -> Unit,
    onOpenToc: () -> Unit,
    onBookmark: () -> Unit,
    onCycleFontScale: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ink.colors
    val fontLabel = when (ReaderFontScale.normalize(fontScale)) {
        ReaderFontScale.SMALL -> stringResource(R.string.reader_font_small)
        ReaderFontScale.LARGE -> stringResource(R.string.reader_font_large)
        else -> stringResource(R.string.reader_font_normal)
    }
    Row(
        modifier.fillMaxWidth().height(56.dp).background(colors.background).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            onClick = onBack,
            modifier = Modifier.heightIn(min = 48.dp).testTag("reader_back"),
        ) {
            Text(stringResource(R.string.action_back), style = InkType.chip, color = colors.primary)
        }
        Text(
            title,
            Modifier.weight(1f).padding(horizontal = 4.dp),
            style = InkType.chip,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(
            onClick = onOpenToc,
            modifier = Modifier.heightIn(min = 48.dp).testTag("reader_toc"),
        ) {
            Text(stringResource(R.string.reader_toc), style = InkType.chip, color = colors.primary)
        }
        TextButton(
            onClick = onBookmark,
            enabled = bookmarkEnabled,
            modifier = Modifier.heightIn(min = 48.dp).testTag("reader_bookmark"),
        ) {
            Text(
                bookmarkLabel,
                style = InkType.chip,
                color = if (bookmarkEnabled) colors.primary else colors.muted,
            )
        }
        TextButton(
            onClick = onCycleFontScale,
            modifier = Modifier.heightIn(min = 48.dp).testTag("reader_font"),
        ) {
            Text(
                stringResource(R.string.reader_font, fontLabel),
                style = InkType.chip,
                color = colors.primary,
            )
        }
    }
}

@Composable
private fun ReaderBottomBar(
    progressText: String,
    prevLabel: String,
    nextLabel: String,
    canPrev: Boolean,
    canNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ink.colors
    Row(
        modifier.fillMaxWidth().height(48.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            onClick = onPrev,
            enabled = canPrev,
            modifier = Modifier.heightIn(min = 48.dp).testTag("reader_prev"),
        ) {
            Text(prevLabel, style = InkType.chip)
        }
        Text(
            progressText,
            modifier = Modifier.weight(1f).testTag("reader_progress_line"),
            style = InkType.chip,
            color = colors.muted,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(
            onClick = onNext,
            enabled = canNext,
            modifier = Modifier.heightIn(min = 48.dp).testTag("reader_next"),
        ) {
            Text(nextLabel, style = InkType.chip)
        }
    }
}

@Composable
private fun ReaderTocDialog(
    chapters: List<BookChapterSummary>,
    currentOrdinal: Int?,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    val colors = Ink.colors
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("reader_toc_close"),
                    ) {
                        Text(stringResource(R.string.action_back), style = InkType.chip, color = colors.primary)
                    }
                    Text(
                        stringResource(R.string.reader_toc),
                        Modifier.weight(1f),
                        style = InkType.sectionHeading,
                        color = colors.ink,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.width(64.dp))
                }
                HorizontalDivider(color = colors.edge)
                LazyColumn(Modifier.fillMaxSize().testTag("reader_toc_list")) {
                    items(chapters, key = { it.id }) { item ->
                        val current = currentOrdinal == item.ordinal
                        Column(
                            Modifier.fillMaxWidth()
                                .clickable { onSelect(item.ordinal) }
                                .padding(horizontal = InkDimens.pagePadding(), vertical = 12.dp)
                                .testTag("reader_toc_item_${item.ordinal}"),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.book_chapter_number, item.ordinal + 1),
                                    style = InkType.chip,
                                    color = if (current) colors.primary else colors.ink,
                                )
                                if (current) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        stringResource(R.string.reader_toc_current),
                                        style = InkType.chip,
                                        color = colors.primary,
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                EntryRules.displayTitle(item.title, item.preview),
                                style = InkType.sectionHeading,
                                color = colors.ink,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            val imagePart = if (item.imageCount > 0) {
                                " · " + stringResource(R.string.book_image_count, item.imageCount)
                            } else {
                                ""
                            }
                            Text(
                                DiaryDates.formatDate(item.diaryDate) + " · " +
                                    DiaryDates.formatMinute(item.minute) + imagePart,
                                style = InkType.chip,
                                color = colors.muted,
                            )
                            Spacer(Modifier.height(8.dp))
                            HorizontalDivider(color = colors.edge)
                        }
                    }
                }
            }
        }
    }
}
