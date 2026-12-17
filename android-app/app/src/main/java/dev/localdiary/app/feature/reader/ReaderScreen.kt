package dev.localdiary.app.feature.reader

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.localdiary.app.R
import dev.localdiary.app.data.files.AssetStore
import dev.localdiary.app.data.reader.ReaderFontScale
import dev.localdiary.app.data.reader.ReaderPreferences
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.DiaryDates
import dev.localdiary.app.domain.EntryRules
import dev.localdiary.app.domain.model.BookChapterSummary
import dev.localdiary.app.domain.model.BookProgress
import dev.localdiary.app.domain.model.ReadingChapter
import dev.localdiary.app.feature.book.BookCover
import dev.localdiary.app.ui.theme.DiaryColors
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
    val scope = rememberCoroutineScope()
    ReaderScreen(
        state = state,
        fontScale = fontScale,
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
    modifier: Modifier = Modifier,
) {
    val colors = Ink.colors
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val snackbarHostState = remember { SnackbarHostState() }
    val progressFailedMessage = stringResource(R.string.reader_progress_failed)
    var toolbarVisible by rememberSaveable { mutableStateOf(true) }
    var showToc by rememberSaveable { mutableStateOf(false) }
    var expandedTitle by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state.progressFailed, progressFailedMessage) {
        if (state.progressFailed) {
            snackbarHostState.showSnackbar(progressFailedMessage)
            onDismissProgressError()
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
        val layout: ReaderChapterLayout? = remember(
            chapter?.id,
            chapter?.body,
            chapter?.title,
            chapter?.diaryDate,
            chapter?.minute,
            chapter?.images?.size,
            contentWidthPx,
            contentHeightPx,
            fontScale,
            density,
            measurer,
        ) {
            if (chapter == null) {
                null
            } else {
                buildChapterLayout(
                    chapter = chapter,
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
            }
        }
        val pages = layout?.pages.orEmpty()
        var pageIndex by remember(chapter?.id, layout, state.navigationId) {
            mutableIntStateOf(
                when {
                    chapter == null || layout == null -> 0
                    state.preferLastPage -> layout.pages.lastIndex
                    else -> ReaderPagination.resolvePage(layout.pages, chapter.body.length, state.anchor)
                },
            )
        }
        val safePageIndex = pageIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        val chapterReady = state.place == ReaderPlace.CHAPTER &&
            chapter != null && layout != null && !state.chapterLoading && !state.chapterError

        fun goPrev() {
            when (state.place) {
                ReaderPlace.COVER -> Unit
                ReaderPlace.END -> onPrevFromEnd()
                ReaderPlace.CHAPTER -> {
                    if (!chapterReady || chapter == null) return
                    if (safePageIndex > 0) {
                        onPageSettled(pages[safePageIndex - 1].anchor)
                        pageIndex = safePageIndex - 1
                    } else {
                        onPrevChapter(chapter.ordinal)
                    }
                }
            }
        }

        fun goNext() {
            when (state.place) {
                ReaderPlace.COVER -> {
                    if (!state.loading && !state.missing && !state.error) onEnterBook()
                }
                ReaderPlace.END -> Unit
                ReaderPlace.CHAPTER -> {
                    if (!chapterReady || chapter == null) return
                    if (safePageIndex + 1 < pages.size) {
                        onPageSettled(pages[safePageIndex + 1].anchor)
                        pageIndex = safePageIndex + 1
                    } else {
                        onNextChapter(chapter.ordinal)
                    }
                }
            }
        }

        LaunchedEffect(state.place, chapter?.id, layout, state.preferLastPage) {
            if (state.place == ReaderPlace.CHAPTER && state.preferLastPage && chapter != null && layout != null) {
                onLastPageSettled(layout.pages.last().anchor)
            }
        }

        Canvas(Modifier.fillMaxSize()) {
            drawRoundRect(
                color = colors.paper,
                topLeft = Offset(pageLeftPx, pageTopPx),
                size = Size(pageWidthPx, pageHeightPx),
                cornerRadius = CornerRadius(pageCornerPx, pageCornerPx),
            )
        }

        if (chapter != null && layout != null && state.place == ReaderPlace.CHAPTER) {
            ReaderChapterPage(
                chapter = chapter,
                layout = layout,
                pageIndex = safePageIndex,
                contentLeft = contentLeftPx,
                contentTop = contentTopPx,
                contentRight = contentRightPx,
                contentBottom = contentBottomPx,
                cornerRadius = pageCornerPx,
                colors = colors,
                measurer = measurer,
                store = store,
                imageEdge = maxOf(contentWidthPx, contentHeightPx),
                modifier = Modifier.fillMaxSize(),
            )
        }

        Box(
            Modifier.fillMaxSize().pointerInput(
                state.place,
                state.navigationId,
                state.chapterLoading,
                state.chapterError,
                safePageIndex,
                layout,
                chapter?.id,
            ) {
                detectTapGestures { position ->
                    val width = size.width.toFloat()
                    if (state.place == ReaderPlace.CHAPTER) {
                        if (!chapterReady || chapter == null || layout == null) {
                            toolbarVisible = !toolbarVisible
                            return@detectTapGestures
                        }
                        if (safePageIndex == 0 && layout.titleOverflow) {
                            val x = position.x - contentLeftPx
                            val y = position.y - contentTopPx
                            if (x in layout.titleBounds.left..layout.titleBounds.right &&
                                y in layout.titleBounds.top..layout.titleBounds.bottom
                            ) {
                                expandedTitle = layout.titleText
                                return@detectTapGestures
                            }
                        }
                        when {
                            position.x < width * 0.3f -> goPrev()
                            position.x > width * 0.7f -> goNext()
                            else -> toolbarVisible = !toolbarVisible
                        }
                    } else if (state.place == ReaderPlace.COVER) {
                        when {
                            !state.loading && !state.missing && !state.error && position.x > width * 0.7f -> onEnterBook()
                            position.x >= width * 0.3f -> toolbarVisible = !toolbarVisible
                        }
                    } else {
                        when {
                            position.x < width * 0.3f -> onPrevFromEnd()
                            position.x >= width * 0.3f && position.x <= width * 0.7f ->
                                toolbarVisible = !toolbarVisible
                        }
                    }
                }
            },
        )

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
            ReaderToolbar(
                title = state.book?.title.orEmpty(),
                fontScale = fontScale,
                onBack = onBack,
                onOpenToc = { showToc = true },
                onCycleFontScale = onCycleFontScale,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }

        val chapterNumber = state.chapters.indexOfFirst { it.ordinal == chapter?.ordinal } + 1
        val progressText = when {
            state.place == ReaderPlace.CHAPTER && chapter != null && layout != null ->
                stringResource(
                    R.string.reader_progress,
                    chapterNumber.coerceAtLeast(1),
                    state.chapters.size,
                    safePageIndex + 1,
                    pages.size,
                )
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
            canPrev = canPrev,
            canNext = canNext,
            onPrev = { goPrev() },
            onNext = { goNext() },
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
    }
}

@Composable
private fun ReaderChapterPage(
    chapter: ReadingChapter,
    layout: ReaderChapterLayout,
    pageIndex: Int,
    contentLeft: Float,
    contentTop: Float,
    contentRight: Float,
    contentBottom: Float,
    cornerRadius: Float,
    colors: DiaryColors,
    measurer: TextMeasurer,
    store: AssetStore?,
    imageEdge: Int,
    modifier: Modifier = Modifier,
) {
    val page = layout.pages.getOrNull(pageIndex) ?: return
    var images by remember(chapter.id) { mutableStateOf<Map<Int, Bitmap?>>(emptyMap()) }
    LaunchedEffect(chapter.id, store, imageEdge) {
        val loaded = LinkedHashMap<Int, Bitmap?>()
        chapter.images.forEachIndexed { index, hash ->
            val bitmap = try {
                store?.load(hash, imageEdge, false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            loaded[index] = bitmap
            images = LinkedHashMap(loaded)
        }
    }
    val missingTitle = stringResource(R.string.reader_image_missing)
    val missingHint = stringResource(R.string.reader_image_missing_hint)
    val placeholderTitleStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 17.sp,
        lineHeight = 26.sp,
        color = colors.muted,
    )
    val placeholderHintStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 14.sp,
        lineHeight = 22.sp,
        color = colors.muted,
    )
    val contentWidth = (contentRight - contentLeft).coerceAtLeast(1f).toInt()
    val placeholderTitleLayout = remember(missingTitle, colors, measurer) {
        measurer.measure(AnnotatedString(missingTitle), placeholderTitleStyle)
    }
    val placeholderHintLayout = remember(missingHint, colors, measurer, contentWidth) {
        measurer.measure(
            AnnotatedString(missingHint),
            placeholderHintStyle,
            constraints = Constraints(maxWidth = contentWidth),
        )
    }
    val hintGapPx = with(LocalDensity.current) { 6.dp.toPx() }
    val imageDescription: String? = when {
        page.kind != ReaderPageKind.IMAGE || page.imageIndex == null -> null
        images[page.imageIndex] != null -> stringResource(R.string.reader_image_page, page.imageIndex + 1)
        images.containsKey(page.imageIndex) -> missingTitle + "，" + missingHint
        else -> stringResource(R.string.reader_image_loading)
    }

    Canvas(
        if (imageDescription != null) {
            modifier.semantics { contentDescription = imageDescription }
        } else {
            modifier
        },
    ) {
        when (page.kind) {
            ReaderPageKind.IMAGE -> {
                val index = page.imageIndex ?: return@Canvas
                val contentW = (contentRight - contentLeft).coerceAtLeast(1f)
                val contentH = (contentBottom - contentTop).coerceAtLeast(1f)
                val panelLeft = contentLeft + contentW * 0.08f
                val panelTop = contentTop + contentH * 0.2f
                val panelWidth = contentW * 0.84f
                val panelHeight = contentH * 0.6f
                val bitmap = images[index]
                if (bitmap != null) {
                    val scale = minOf(contentW / bitmap.width, contentH / bitmap.height)
                    val dstW = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
                    val dstH = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
                    val left = contentLeft + (contentW - dstW) / 2f
                    val top = contentTop + (contentH - dstH) / 2f
                    drawImage(
                        image = bitmap.asImageBitmap(),
                        dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                        dstSize = IntSize(dstW, dstH),
                    )
                } else {
                    drawRoundRect(
                        color = colors.panel,
                        topLeft = Offset(panelLeft, panelTop),
                        size = Size(panelWidth, panelHeight),
                        cornerRadius = CornerRadius(cornerRadius, cornerRadius),
                    )
                    if (images.containsKey(index)) {
                        val centerY = panelTop + panelHeight / 2f
                        val titleX = panelLeft + (panelWidth - placeholderTitleLayout.size.width) / 2f
                        drawText(
                            placeholderTitleLayout,
                            topLeft = Offset(titleX, centerY - placeholderTitleLayout.size.height),
                        )
                        val hintX = panelLeft + (panelWidth - placeholderHintLayout.size.width) / 2f
                        drawText(
                            placeholderHintLayout,
                            topLeft = Offset(hintX, centerY + hintGapPx),
                        )
                    }
                }
            }
            ReaderPageKind.TITLE, ReaderPageKind.TEXT -> {
                if (page.kind == ReaderPageKind.TITLE) {
                    drawText(layout.dateLayout, topLeft = Offset(contentLeft, contentTop))
                    drawText(
                        layout.titleLayout,
                        topLeft = Offset(
                            contentLeft,
                            contentTop + layout.dateLayout.size.height + layout.dateTitleGapPx,
                        ),
                    )
                }
                var y = if (page.kind == ReaderPageKind.TITLE) {
                    contentTop + layout.titleBlockHeightPx
                } else {
                    contentTop
                }
                clipRect(left = contentLeft, top = contentTop, right = contentRight, bottom = contentBottom) {
                    for (slice in page.slices) {
                        val line = layout.lines[slice.logicalLine]
                        val textLayout = line.layout
                        if (textLayout != null) {
                            drawText(
                                textLayout,
                                topLeft = Offset(
                                    contentLeft,
                                    y - textLayout.getLineTop(slice.startVisualLine),
                                ),
                            )
                        }
                        y += (slice.startVisualLine until (slice.startVisualLine + slice.lineCount))
                            .sumOf { line.heights[it] }.toFloat()
                    }
                }
            }
        }
    }
}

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
private fun ReaderToolbar(
    title: String,
    fontScale: Float,
    onBack: () -> Unit,
    onOpenToc: () -> Unit,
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
            modifier = Modifier.testTag("reader_prev"),
        ) {
            Text(stringResource(R.string.reader_prev_page), style = InkType.chip)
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
            modifier = Modifier.testTag("reader_next"),
        ) {
            Text(stringResource(R.string.reader_next_page), style = InkType.chip)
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
