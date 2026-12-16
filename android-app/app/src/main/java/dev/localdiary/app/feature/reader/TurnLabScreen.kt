package dev.localdiary.app.feature.reader

import android.app.Activity
import android.graphics.BitmapFactory
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.localdiary.app.R
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TurnLabScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val colors = Ink.colors
    val density = LocalDensity.current
    val resources = LocalResources.current
    val viewConfiguration = LocalViewConfiguration.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer()
    val imageBitmap = remember(resources) {
        BitmapFactory.decodeResource(resources, R.drawable.shanxin_art).asImageBitmap()
    }
    val styles = remember(colors) {
        LabStyles(
            title = InkType.sectionHeading.copy(color = colors.ink),
            date = TextStyle(
                fontFamily = FontFamily.Serif,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                letterSpacing = 1.2.sp,
                color = colors.muted,
            ),
            body = TextStyle(
                fontFamily = FontFamily.Serif,
                fontSize = 17.sp,
                lineHeight = 30.6.sp,
                letterSpacing = 0.45.sp,
                color = colors.print,
            ),
            coverTitle = InkType.wordmark.copy(
                fontSize = 26.sp,
                lineHeight = 36.sp,
                color = colors.ink,
            ),
            coverSubtitle = TextStyle(
                fontFamily = FontFamily.Serif,
                fontSize = 14.sp,
                lineHeight = 22.sp,
                letterSpacing = 0.8.sp,
                color = colors.muted,
            ),
            coverHint = TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontSize = 12.sp,
                lineHeight = 20.sp,
                color = colors.muted,
            ),
        )
    }
    val reducedMotion = remember {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
    val gestureTracker = remember(viewConfiguration.touchSlop) {
        TurnGestureTracker(viewConfiguration.touchSlop)
    }
    val window = activity?.window
    val frameRecorder = remember(window) { window?.let { FrameMetricsRecorder(it) } }

    var mode by remember { mutableStateOf(TurnMode.FOLD) }
    var toolbarVisible by remember { mutableStateOf(true) }
    var benchmarkActive by remember { mutableStateOf(false) }
    var benchmarkProgress by remember { mutableIntStateOf(0) }
    var benchmarkResult by remember { mutableStateOf<BenchmarkResult?>(null) }
    var showResultDialog by remember { mutableStateOf(false) }
    var benchmarkError by remember { mutableStateOf<String?>(null) }
    var benchmarkJob by remember { mutableStateOf<Job?>(null) }
    var saveMessage by remember { mutableStateOf<String?>(null) }

    val currentReducedMotion by rememberUpdatedState(reducedMotion)
    val currentBenchmarkActive by rememberUpdatedState(benchmarkActive)
    val tempo = 1f

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.paper),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding(),
        ) {
        val canvasWidthPx = constraints.maxWidth
        val canvasHeightPx = constraints.maxHeight
        val horizontalMarginPx = with(density) { 28.dp.roundToPx() }
        val topMarginPx = with(density) { 120.dp.roundToPx() }
        val bottomMarginPx = with(density) { 32.dp.roundToPx() }
        val contentLeftPx = horizontalMarginPx.toFloat()
        val contentTopPx = topMarginPx.toFloat()
        val contentWidthPx = (canvasWidthPx - horizontalMarginPx * 2).coerceAtLeast(1)
        val contentHeightPx = (canvasHeightPx - topMarginPx - bottomMarginPx).coerceAtLeast(1)
        val titleGapPx = with(density) { 8.dp.toPx() }
        val dateGapPx = with(density) { 20.dp.toPx() }
        val foldBandPx = with(density) { 48.dp.toPx() }

        val pages = remember(
            contentWidthPx,
            contentHeightPx,
            density.fontScale,
            measurer,
            imageBitmap,
            styles,
        ) {
            paginateLabPages(
                measurer = measurer,
                styles = styles,
                samples = readerSamples,
                config = LabPaginationConfig(
                    contentWidthPx = contentWidthPx,
                    contentHeightPx = contentHeightPx,
                    titleGapPx = titleGapPx,
                    dateGapPx = dateGapPx,
                    imageBitmap = imageBitmap,
                ),
            )
        }
        val playback = remember { TurnPlaybackState(initialPage = 0, initialPageCount = 1) }
        LaunchedEffect(pages.size) {
            playback.updatePageCount(pages.size)
        }
        LaunchedEffect(contentWidthPx, contentHeightPx, density.fontScale) {
            playback.onSizeChanged()
        }

        val metrics = remember(
            contentLeftPx,
            contentTopPx,
            contentWidthPx,
            contentHeightPx,
            titleGapPx,
            dateGapPx,
            foldBandPx,
            colors,
        ) {
            LabDrawMetrics(
                contentLeftPx = contentLeftPx,
                contentTopPx = contentTopPx,
                contentWidthPx = contentWidthPx.toFloat(),
                contentHeightPx = contentHeightPx.toFloat(),
                titleGapPx = titleGapPx,
                dateGapPx = dateGapPx,
                foldBandPx = foldBandPx,
                paper = colors.paper,
                ink = colors.ink,
                muted = colors.muted,
                accent = colors.accent,
                print = colors.print,
            )
        }

        val cancelBenchmark: () -> Unit = {
            benchmarkJob?.cancel()
            benchmarkJob = null
            frameRecorder?.cancel()
            playback.cancelAnimation()
            benchmarkActive = false
            benchmarkProgress = 0
        }
        val currentCancelBenchmark by rememberUpdatedState(cancelBenchmark)

        DisposableEffect(lifecycleOwner, gestureTracker, playback) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) {
                    gestureTracker.cancel { playback.cancelGesture() }
                    playback.cancelAnimation()
                    currentCancelBenchmark()
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                gestureTracker.cancel { playback.cancelGesture() }
                playback.cancelAnimation()
                benchmarkJob?.cancel()
                frameRecorder?.cancel()
            }
        }

        val startBenchmark: () -> Unit = {
            if (!benchmarkActive && pages.size > 1) {
                benchmarkResult = null
                showResultDialog = false
                benchmarkError = null
                benchmarkProgress = 0
                benchmarkActive = true
                playback.resetTo(0)
                benchmarkJob = scope.launch {
                    val startedAt = SystemClock.elapsedRealtime()
                    try {
                        repeat(3) {
                            playback.autoTurn(reducedMotion = false, tempo = 1f)
                        }
                        playback.resetTo(0)
                        val startHeap = captureHeapSnapshot()
                        frameRecorder?.start()
                        for (index in 1..100) {
                            ensureActive()
                            if (playback.state.page >= pages.lastIndex) {
                                playback.resetTo(0)
                            }
                            playback.autoTurn(reducedMotion = false, tempo = 1f)
                            benchmarkProgress = index
                        }
                        val frames = frameRecorder?.stop() ?: emptyList()
                        val endHeap = captureHeapSnapshot()
                        val activityForResult = activity
                        if (activityForResult == null) {
                            benchmarkError = "无法取得 Activity，无法读取刷新率"
                        } else {
                            benchmarkResult = buildBenchmarkResult(
                                context = context,
                                activity = activityForResult,
                                mode = mode,
                                pageCount = pages.size,
                                startHeap = startHeap,
                                endHeap = endHeap,
                                frameMs = frames,
                                durationMs = SystemClock.elapsedRealtime() - startedAt,
                                warmupTurns = 3,
                                measuredTurns = 100,
                            )
                            showResultDialog = true
                        }
                    } catch (cancelled: CancellationException) {
                        frameRecorder?.cancel()
                        throw cancelled
                    } catch (error: Throwable) {
                        frameRecorder?.cancel()
                        benchmarkError = error.message ?: error::class.simpleName ?: "unknown"
                    } finally {
                        benchmarkActive = false
                    }
                }
            }
        }

        val gestureModifier = Modifier
            .fillMaxSize()
            .pointerInteropFilter { event ->
                if (currentBenchmarkActive) {
                    return@pointerInteropFilter true
                }
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        gestureTracker.onDown(event.x, event.y)
                        true
                    }
                    MotionEvent.ACTION_POINTER_DOWN -> {
                        gestureTracker.cancel { playback.cancelGesture() }
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        gestureTracker.onMove(
                            x = event.x,
                            y = event.y,
                            eventTimeMs = event.eventTime,
                            pointerCount = event.pointerCount,
                            widthPx = canvasWidthPx.toFloat(),
                            atBoundary = { direction -> playback.atBoundary(direction) },
                            onBegin = { direction -> playback.beginDrag(direction) },
                            onUpdate = { progress -> playback.updateDrag(progress) },
                            onCancel = { playback.cancelGesture() },
                        )
                    }
                    MotionEvent.ACTION_UP -> {
                        gestureTracker.onUp(
                            x = event.x,
                            y = event.y,
                            eventTimeMs = event.eventTime,
                            pointerCount = event.pointerCount,
                            widthPx = canvasWidthPx.toFloat(),
                            density = density.density,
                            atBoundary = { direction -> playback.atBoundary(direction) },
                            onRelease = { outcome, _ ->
                                playback.releaseDrag(
                                    outcome = outcome,
                                    reducedMotion = currentReducedMotion,
                                    tempo = tempo,
                                    scope = scope,
                                )
                            },
                            onTap = { zone ->
                                when (zone) {
                                    TapZone.LEFT -> playback.tapTurn(
                                        direction = TurnDirection.PREVIOUS,
                                        reducedMotion = currentReducedMotion,
                                        tempo = tempo,
                                        scope = scope,
                                    )
                                    TapZone.RIGHT -> playback.tapTurn(
                                        direction = TurnDirection.NEXT,
                                        reducedMotion = currentReducedMotion,
                                        tempo = tempo,
                                        scope = scope,
                                    )
                                    TapZone.MIDDLE -> toolbarVisible = !toolbarVisible
                                }
                            },
                            onCancel = { playback.cancelGesture() },
                        )
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        gestureTracker.cancel { playback.cancelGesture() }
                        false
                    }
                    MotionEvent.ACTION_POINTER_UP -> {
                        if (event.pointerCount > 1) {
                            gestureTracker.cancel { playback.cancelGesture() }
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            }

        Canvas(
            modifier = gestureModifier,
        ) {
            drawTurnScene(
                pages = pages,
                state = playback.state,
                mode = mode,
                metrics = metrics,
            )
        }

        if (toolbarVisible) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                color = colors.background.copy(alpha = 0.90f),
                shape = RoundedCornerShape(14.dp),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = onBack,
                            enabled = !benchmarkActive,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text("返回", style = InkType.chip)
                        }
                        Text(
                            text = "T03 翻页试验",
                            style = InkType.chip,
                            color = colors.ink,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${playback.state.page + 1} / ${pages.size}",
                            style = InkType.chip,
                            color = colors.muted,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = {
                                mode = if (mode == TurnMode.FOLD) TurnMode.FLAT else TurnMode.FOLD
                            },
                            enabled = !benchmarkActive,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text(
                                text = if (mode == TurnMode.FOLD) "模式：折痕" else "模式：平移",
                                style = InkType.chip,
                            )
                        }
                        TextButton(
                            onClick = startBenchmark,
                            enabled = !benchmarkActive,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text("性能测试 100 翻", style = InkType.chip)
                        }
                        TextButton(
                            onClick = { showResultDialog = true },
                            enabled = !benchmarkActive && benchmarkResult != null,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text("结果", style = InkType.chip)
                        }
                    }
                }
            }
            Text(
                text = "左右拖动翻页 · 轻点左右翻页 · 中间点按隐藏工具栏",
                style = InkType.chip,
                color = colors.muted,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp),
            )
        }

        if (benchmarkActive) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = 52.dp),
                color = colors.ink,
                shape = RoundedCornerShape(14.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "性能测试中 $benchmarkProgress/100",
                        style = InkType.chip,
                        color = colors.onPrimary,
                    )
                    Spacer(Modifier.width(10.dp))
                    TextButton(
                        onClick = cancelBenchmark,
                        colors = ButtonDefaults.textButtonColors(contentColor = colors.onPrimary),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text("取消", style = InkType.chip)
                    }
                }
            }
        }

        benchmarkError?.let { error ->
            Text(
                text = "性能测试失败：$error",
                style = InkType.chip,
                color = colors.accent,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 90.dp),
            )
        }

        val result = benchmarkResult
        if (showResultDialog && result != null) {
            AlertDialog(
                onDismissRequest = { showResultDialog = false },
                title = {
                    Text(
                        text = "T03 性能测试结果",
                        style = InkType.sectionHeading,
                        color = colors.ink,
                    )
                },
                text = {
                    Column {
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState()),
                        ) {
                            Text(
                                text = result.summaryText(),
                                style = TextStyle(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 17.sp,
                                    color = colors.ink,
                                ),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(
                                onClick = {
                                    copyJsonToClipboard(context, result.toJsonString())
                                    saveMessage = "已复制 JSON 到剪贴板"
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp),
                            ) {
                                Text("复制 JSON", style = InkType.chip)
                            }
                            TextButton(
                                onClick = {
                                    shareJson(context, activity, result.toJsonString())
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp),
                            ) {
                                Text("分享", style = InkType.chip)
                            }
                            TextButton(
                                onClick = {
                                    val json = result.toJsonString()
                                    val path = saveBenchmarkResultFile(context, json)
                                    if (path != null) {
                                        benchmarkResult = result.copy(savePath = path)
                                        saveMessage = "已保存：$path"
                                    } else {
                                        saveMessage = "保存失败"
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp),
                            ) {
                                Text("保存文件", style = InkType.chip)
                            }
                        }
                        saveMessage?.let { message ->
                            Text(
                                text = message,
                                style = InkType.chip,
                                color = colors.muted,
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showResultDialog = false }) {
                        Text("关闭")
                    }
                },
            )
        }
    }
    }
}

private fun copyJsonToClipboard(context: Context, json: String) {
    runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return@runCatching
        clipboard.setPrimaryClip(ClipData.newPlainText("素记 T03 翻页试验结果", json))
    }
}

private fun shareJson(context: Context, activity: Activity?, json: String) {
    runCatching {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "素记 T03 翻页试验结果")
            putExtra(Intent.EXTRA_TEXT, json)
        }
        val chooser = Intent.createChooser(send, "分享 T03 结果")
        if (activity != null) {
            activity.startActivity(chooser)
        } else {
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        }
    }
}
