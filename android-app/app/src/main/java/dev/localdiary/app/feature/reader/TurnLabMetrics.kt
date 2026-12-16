package dev.localdiary.app.feature.reader

import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.provider.Settings
import android.view.FrameMetrics
import android.view.Window
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

data class HeapSnapshot(
    val javaHeapUsedBytes: Long,
    val nativeHeapBytes: Long,
    val pssKb: Long,
    val gcBytesAllocated: Long?,
    val gcBytesFreed: Long?,
    val gcCount: Long?,
    val objectsAllocated: Long?,
)

fun captureHeapSnapshot(): HeapSnapshot {
    val runtime = Runtime.getRuntime()
    return HeapSnapshot(
        javaHeapUsedBytes = runtime.totalMemory() - runtime.freeMemory(),
        nativeHeapBytes = Debug.getNativeHeapAllocatedSize(),
        pssKb = runCatching { Debug.getPss() }.getOrDefault(0L),
        gcBytesAllocated = runtimeStat("art.gc.bytes-allocated"),
        gcBytesFreed = runtimeStat("art.gc.bytes-freed"),
        gcCount = runtimeStat("art.gc.gc-count"),
        objectsAllocated = runtimeStat("art.gc.objects-allocated"),
    )
}

private fun runtimeStat(name: String): Long? =
    runCatching { Debug.getRuntimeStat(name)?.toLongOrNull() }.getOrNull()

/**
 * Collects actual frame work duration (FrameMetrics.TOTAL_DURATION, API 24+)
 * only while the benchmark is measuring; no per-frame allocations are kept
 * beyond the reusable metrics object supplied by the platform.
 */
class FrameMetricsRecorder(private val window: Window) {
    private val lock = Any()
    private val frames = ArrayList<Float>(4096)
    private var active = false
    private var thread: HandlerThread? = null

    private val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        val totalNanos = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
        synchronized(lock) {
            if (active && totalNanos >= 0L) {
                frames.add(totalNanos / 1_000_000f)
            }
        }
    }

    fun start() {
        cancel()
        synchronized(lock) {
            frames.clear()
            active = true
        }
        val handlerThread = HandlerThread("t03-frame-metrics")
        handlerThread.start()
        thread = handlerThread
        window.addOnFrameMetricsAvailableListener(listener, Handler(handlerThread.looper))
    }

    fun stop(): List<Float> {
        val handlerThread = thread
        synchronized(lock) { active = false }
        window.removeOnFrameMetricsAvailableListener(listener)
        handlerThread?.quitSafely()
        thread = null
        return synchronized(lock) { frames.toList() }
    }

    fun cancel() {
        val handlerThread = thread
        synchronized(lock) {
            active = false
            frames.clear()
        }
        if (handlerThread != null) {
            window.removeOnFrameMetricsAvailableListener(listener)
            handlerThread.quitSafely()
            thread = null
        }
    }
}

data class BenchmarkResult(
    val generatedAt: String,
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
    val sdkInt: Int,
    val refreshRateHz: Float,
    val debuggable: Boolean,
    val appVersion: String,
    val animatorDurationScale: Float,
    val mode: String,
    val pageCount: Int,
    val warmupTurns: Int,
    val measuredTurns: Int,
    val frameCount: Int,
    val p50Ms: Double,
    val p90Ms: Double,
    val p95Ms: Double,
    val p99Ms: Double,
    val maxMs: Double,
    val framesOver50Ms: Int,
    val framesOver50Percent: Double,
    val heapStart: HeapSnapshot,
    val heapEnd: HeapSnapshot,
    val javaHeapDeltaBytes: Long,
    val nativeHeapDeltaBytes: Long,
    val allocBytesDelta: Long?,
    val gcCountDelta: Long?,
    val durationMs: Long,
    val frameMs: List<Double>,
    val savePath: String? = null,
) {
    fun summaryText(): String = buildString {
        appendLine("设备: $manufacturer $model (Android $androidRelease / API $sdkInt)")
        appendLine("刷新率: ${format(refreshRateHz.toDouble())} Hz | debuggable=$debuggable | app $appVersion")
        appendLine("动画缩放: ${format(animatorDurationScale.toDouble())} | 模式: $mode | 页数: $pageCount")
        appendLine("预热 $warmupTurns 次，测量 $measuredTurns 次，帧数 $frameCount，耗时 ${durationMs / 1000.0} s")
        appendLine("帧耗时 ms: P50=${format(p50Ms)} P90=${format(p90Ms)} P95=${format(p95Ms)} P99=${format(p99Ms)} max=${format(maxMs)}")
        appendLine(">50ms 帧: $framesOver50Ms (${format(framesOver50Percent)}%)")
        appendLine("Java 堆 Δ: ${formatBytes(javaHeapDeltaBytes)} | Native 堆 Δ: ${formatBytes(nativeHeapDeltaBytes)}")
        appendLine("PSS: ${heapStart.pssKb} KB -> ${heapEnd.pssKb} KB")
        appendLine("ART 分配 Δ: ${allocBytesDelta?.let { formatBytes(it) } ?: "n/a"} | GC 次数 Δ: ${gcCountDelta ?: "n/a"}")
        savePath?.let { appendLine("JSON 文件: $it") }
    }

    fun toJsonString(): String {
        val root = JSONObject()
        root.put("task", "T03")
        root.put("generatedAt", generatedAt)
        root.put("device", JSONObject().apply {
            put("manufacturer", manufacturer)
            put("model", model)
            put("androidRelease", androidRelease)
            put("sdkInt", sdkInt)
            put("refreshRateHz", round2(refreshRateHz.toDouble()))
            put("debuggable", debuggable)
            put("appVersion", appVersion)
        })
        root.put("setup", JSONObject().apply {
            put("animatorDurationScale", round2(animatorDurationScale.toDouble()))
            put("mode", mode)
            put("pageCount", pageCount)
            put("warmupTurns", warmupTurns)
            put("measuredTurns", measuredTurns)
            put("durationMs", durationMs)
        })
        root.put("frames", JSONObject().apply {
            put("count", frameCount)
            put("p50Ms", round2(p50Ms))
            put("p90Ms", round2(p90Ms))
            put("p95Ms", round2(p95Ms))
            put("p99Ms", round2(p99Ms))
            put("maxMs", round2(maxMs))
            put("over50ms", framesOver50Ms)
            put("over50msPercent", round2(framesOver50Percent))
            put("frameMs", JSONArray().apply { frameMs.forEach { put(round2(it)) } })
        })
        root.put("heap", JSONObject().apply {
            put("javaHeapStartBytes", heapStart.javaHeapUsedBytes)
            put("javaHeapEndBytes", heapEnd.javaHeapUsedBytes)
            put("javaHeapDeltaBytes", javaHeapDeltaBytes)
            put("nativeHeapStartBytes", heapStart.nativeHeapBytes)
            put("nativeHeapEndBytes", heapEnd.nativeHeapBytes)
            put("nativeHeapDeltaBytes", nativeHeapDeltaBytes)
            put("pssStartKb", heapStart.pssKb)
            put("pssEndKb", heapEnd.pssKb)
            put("artBytesAllocatedStart", heapStart.gcBytesAllocated ?: JSONObject.NULL)
            put("artBytesAllocatedEnd", heapEnd.gcBytesAllocated ?: JSONObject.NULL)
            put("artBytesAllocatedDelta", allocBytesDelta ?: JSONObject.NULL)
            put("artGcCountStart", heapStart.gcCount ?: JSONObject.NULL)
            put("artGcCountEnd", heapEnd.gcCount ?: JSONObject.NULL)
            put("artGcCountDelta", gcCountDelta ?: JSONObject.NULL)
            put("artObjectsAllocatedStart", heapStart.objectsAllocated ?: JSONObject.NULL)
            put("artObjectsAllocatedEnd", heapEnd.objectsAllocated ?: JSONObject.NULL)
        })
        root.put("mode", mode)
        root.put("pageCount", pageCount)
        root.put("warmupTurns", warmupTurns)
        root.put("measuredTurns", measuredTurns)
        savePath?.let { root.put("savePath", it) }
        return root.toString(2)
    }
}

fun buildBenchmarkResult(
    context: Context,
    activity: Activity,
    mode: TurnMode,
    pageCount: Int,
    startHeap: HeapSnapshot,
    endHeap: HeapSnapshot,
    frameMs: List<Float>,
    durationMs: Long,
    warmupTurns: Int = 3,
    measuredTurns: Int = 100,
): BenchmarkResult {
    val sorted = frameMs.map { it.toDouble() }.sorted()
    val frameCount = sorted.size
    fun percentile(fraction: Double): Double {
        if (frameCount == 0) return 0.0
        val index = (ceil(fraction * frameCount).toInt() - 1).coerceIn(0, frameCount - 1)
        return sorted[index]
    }
    val over50 = frameMs.count { it > 50f }
    val appVersion = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        info.versionName ?: "unknown"
    }.getOrDefault("unknown")
    @Suppress("DEPRECATION")
    val refreshRate = activity.windowManager.defaultDisplay.refreshRate
    val animatorScale = runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
    }.getOrDefault(1f)
    return BenchmarkResult(
        generatedAt = java.time.OffsetDateTime.now().toString(),
        manufacturer = Build.MANUFACTURER ?: "unknown",
        model = Build.MODEL ?: "unknown",
        androidRelease = Build.VERSION.RELEASE ?: "unknown",
        sdkInt = Build.VERSION.SDK_INT,
        refreshRateHz = refreshRate,
        debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0,
        appVersion = appVersion,
        animatorDurationScale = animatorScale,
        mode = mode.name,
        pageCount = pageCount,
        warmupTurns = warmupTurns,
        measuredTurns = measuredTurns,
        frameCount = frameCount,
        p50Ms = percentile(0.50),
        p90Ms = percentile(0.90),
        p95Ms = percentile(0.95),
        p99Ms = percentile(0.99),
        maxMs = sorted.lastOrNull() ?: 0.0,
        framesOver50Ms = over50,
        framesOver50Percent = if (frameCount == 0) 0.0 else over50 * 100.0 / frameCount,
        heapStart = startHeap,
        heapEnd = endHeap,
        javaHeapDeltaBytes = endHeap.javaHeapUsedBytes - startHeap.javaHeapUsedBytes,
        nativeHeapDeltaBytes = endHeap.nativeHeapBytes - startHeap.nativeHeapBytes,
        allocBytesDelta = subtractNullable(endHeap.gcBytesAllocated, startHeap.gcBytesAllocated),
        gcCountDelta = subtractNullable(endHeap.gcCount, startHeap.gcCount),
        durationMs = durationMs,
        frameMs = frameMs.map { round2(it.toDouble()) },
    )
}

fun saveBenchmarkResultFile(context: Context, json: String): String? = runCatching {
    val directory = context.getExternalFilesDir("t03") ?: File(context.filesDir, "t03")
    if (!directory.exists()) directory.mkdirs()
    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
    val file = File(directory, "turn-benchmark-$stamp.json")
    file.writeText(json)
    file.absolutePath
}.getOrNull()

private fun subtractNullable(end: Long?, start: Long?): Long? =
    if (end != null && start != null) end - start else null

private fun round2(value: Double): Double = (value * 100.0).roundToInt() / 100.0

private fun format(value: Double): String = String.format(Locale.US, "%.2f", value)

private fun formatBytes(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.2f MiB", mb)
}
