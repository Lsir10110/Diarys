package dev.localdiary.app.feature.reader

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class TurnDirection(val step: Int) {
    NEXT(1),
    PREVIOUS(-1),
}

enum class TurnOutcome {
    COMMIT,
    BOUNCE,
    CANCEL,
}

enum class TapZone {
    LEFT,
    MIDDLE,
    RIGHT,
}

enum class TurnMode {
    FOLD,
    FLAT,
}

/**
 * Pure page-turn thresholds from docs/05-reader.md §4.
 * Distances are in the unit of the width passed in; velocities are dp/s at call sites.
 */
object TurnRules {
    const val DRAG_FRACTION = 0.82f
    const val COMMIT_PROGRESS = 0.38f
    const val FLING_PROGRESS = 0.06f
    const val FLING_VELOCITY_DP_PER_SEC = 850f
    const val REVERSE_VELOCITY_DP_PER_SEC = -700f
    const val SETTLE_BASE_MS = 420f
    const val SETTLE_MIN_MS = 120
    const val SETTLE_MAX_MS = 460
    const val VELOCITY_WINDOW_MS = 100L
    const val DIRECTION_RATIO = 1.2f
    const val TAP_EDGE_FRACTION = 0.30f
    const val BOUNDARY_DAMPING = 0.20f
    const val BOUNDARY_MAX_PROGRESS = 0.12f
    const val LIGHT_TEMPO = 0.75f
    const val SLOW_TEMPO = 1.25f

    fun directionFor(dx: Float, dy: Float, touchSlop: Float): TurnDirection? {
        if (abs(dx) <= touchSlop) return null
        if (abs(dx) <= abs(dy) * DIRECTION_RATIO) return null
        return if (dx < 0f) TurnDirection.NEXT else TurnDirection.PREVIOUS
    }

    fun progressFor(netDxPx: Float, widthPx: Float, atBoundary: Boolean): Float {
        if (widthPx <= 0f) return 0f
        val raw = (netDxPx / (DRAG_FRACTION * widthPx)).coerceIn(0f, 1f)
        if (!atBoundary) return raw
        return (raw * BOUNDARY_DAMPING).coerceIn(0f, BOUNDARY_MAX_PROGRESS)
    }

    fun decide(
        progress: Float,
        velocityDpPerSec: Float,
        atBoundary: Boolean = false,
        cancelled: Boolean = false,
    ): TurnOutcome {
        if (cancelled) return TurnOutcome.CANCEL
        if (atBoundary) return TurnOutcome.BOUNCE
        if (velocityDpPerSec < REVERSE_VELOCITY_DP_PER_SEC) return TurnOutcome.BOUNCE
        if (progress >= COMMIT_PROGRESS) return TurnOutcome.COMMIT
        if (progress >= FLING_PROGRESS && velocityDpPerSec >= FLING_VELOCITY_DP_PER_SEC) {
            return TurnOutcome.COMMIT
        }
        return TurnOutcome.BOUNCE
    }

    fun settleDurationMs(
        remainingFraction: Float,
        reducedMotion: Boolean,
        tempo: Float = 1f,
    ): Int {
        if (reducedMotion) return 0
        val fraction = remainingFraction.coerceIn(0f, 1f)
        val raw = SETTLE_BASE_MS * sqrt(fraction) * tempo.coerceAtLeast(0f)
        return raw.roundToInt().coerceIn(SETTLE_MIN_MS, SETTLE_MAX_MS)
    }

    fun tapZone(xPx: Float, widthPx: Float): TapZone {
        if (widthPx <= 0f) return TapZone.MIDDLE
        val fraction = (xPx / widthPx).coerceIn(0f, 1f)
        return when {
            fraction < TAP_EDGE_FRACTION -> TapZone.LEFT
            fraction > 1f - TAP_EDGE_FRACTION -> TapZone.RIGHT
            else -> TapZone.MIDDLE
        }
    }
}

/**
 * Frame-budget guard from docs/05-reader.md §8: a page turn degrades from the
 * fold rendering to the flat slide once consecutive frames run over the 60 Hz
 * budget (20 ms). It is sticky: once degraded the reader stays on the cheaper
 * rendering until it is left.
 */
class TurnFrameBudget(
    private val budgetMs: Float = 20f,
    private val maxSlowFrames: Int = 3,
) {
    var slowFrames: Int = 0
        private set

    var degraded: Boolean = false
        private set

    /** Returns true once the guard has flipped to degraded. */
    fun onFrame(durationMs: Float): Boolean {
        if (degraded) return true
        if (durationMs > budgetMs) {
            slowFrames += 1
            if (slowFrames >= maxSlowFrames) degraded = true
        } else {
            slowFrames = 0
        }
        return degraded
    }

    fun reset() {
        slowFrames = 0
        degraded = false
    }
}

/** Velocity over the last ~100 ms, using only samples still inside the window. */
class VelocitySampler(private val windowMs: Long = TurnRules.VELOCITY_WINDOW_MS) {
    private data class Sample(val timeMs: Long, val displacementPx: Float)

    private val samples = ArrayDeque<Sample>()

    fun add(timeMs: Long, displacementPx: Float) {
        if (samples.isNotEmpty() && samples.last().timeMs == timeMs) {
            samples.removeLast()
        }
        samples.addLast(Sample(timeMs, displacementPx))
        prune(timeMs)
    }

    fun velocityPxPerSec(releaseTimeMs: Long): Float {
        prune(releaseTimeMs)
        if (samples.size < 2) return 0f
        val first = samples.first()
        val last = samples.last()
        if (releaseTimeMs - last.timeMs > windowMs) return 0f
        val dt = last.timeMs - first.timeMs
        if (dt <= 0L) return 0f
        return (last.displacementPx - first.displacementPx) * 1000f / dt
    }

    fun clear() {
        samples.clear()
    }

    private fun prune(nowMs: Long) {
        while (samples.size > 1 && nowMs - samples.first().timeMs > windowMs) {
            samples.removeFirst()
        }
    }
}

/**
 * Touch state machine for the T03 reader lab. The containing screen feeds it
 * Android MotionEvents so ACTION_CANCEL and multi-touch takeover can restore the
 * confirmed page instead of committing a partial drag.
 */
class TurnGestureTracker(private val touchSlopPx: Float) {
    private var tracking = false
    private var downX = 0f
    private var downY = 0f
    private var direction: TurnDirection? = null
    private var dragging = false
    private var tapCandidate = false
    private val sampler = VelocitySampler()

    fun onDown(x: Float, y: Float) {
        reset()
        tracking = true
        downX = x
        downY = y
        tapCandidate = true
    }

    fun onMove(
        x: Float,
        y: Float,
        eventTimeMs: Long,
        pointerCount: Int,
        widthPx: Float,
        atBoundary: (TurnDirection) -> Boolean,
        onBegin: (TurnDirection) -> Unit,
        onUpdate: (Float) -> Unit,
        onCancel: () -> Unit,
    ): Boolean {
        if (!tracking) return false
        if (pointerCount > 1) {
            onCancel()
            reset()
            return true
        }
        val dx = x - downX
        val dy = y - downY
        if (!dragging) {
            if (abs(dx) <= touchSlopPx && abs(dy) <= touchSlopPx) return false
            val locked = TurnRules.directionFor(dx, dy, touchSlopPx)
            if (locked == null) {
                // Vertical or ambiguous movement: release the gesture, do not swallow it.
                reset()
                onCancel()
                return false
            }
            direction = locked
            dragging = true
            tapCandidate = false
            val net = netDx(locked, dx)
            val progress = TurnRules.progressFor(net, widthPx, atBoundary(locked))
            sampler.clear()
            sampler.add(eventTimeMs, net)
            onBegin(locked)
            onUpdate(progress)
            return true
        }
        val locked = direction ?: return false
        val net = netDx(locked, dx)
        val progress = TurnRules.progressFor(net, widthPx, atBoundary(locked))
        sampler.add(eventTimeMs, net)
        onUpdate(progress)
        return true
    }

    fun onUp(
        x: Float,
        y: Float,
        eventTimeMs: Long,
        pointerCount: Int,
        widthPx: Float,
        density: Float,
        atBoundary: (TurnDirection) -> Boolean,
        onRelease: (TurnOutcome, Float) -> Unit,
        onTap: (TapZone) -> Unit,
        onCancel: () -> Unit,
    ): Boolean {
        if (!tracking) return false
        if (pointerCount > 1) {
            onCancel()
            reset()
            return true
        }
        if (dragging) {
            val locked = direction ?: run {
                reset()
                return false
            }
            val dx = x - downX
            val net = netDx(locked, dx)
            sampler.add(eventTimeMs, net)
            val progress = TurnRules.progressFor(net, widthPx, atBoundary(locked))
            val velocityDpPerSec = if (density > 0f) {
                sampler.velocityPxPerSec(eventTimeMs) / density
            } else {
                0f
            }
            val outcome = TurnRules.decide(
                progress = progress,
                velocityDpPerSec = velocityDpPerSec,
                atBoundary = atBoundary(locked),
            )
            reset()
            onRelease(outcome, velocityDpPerSec)
            return true
        }
        val moved = abs(x - downX) > touchSlopPx || abs(y - downY) > touchSlopPx
        val tapZone = if (tapCandidate && !moved) TurnRules.tapZone(x, widthPx) else null
        reset()
        if (tapZone != null) {
            onTap(tapZone)
            return true
        }
        return false
    }

    fun cancel(onCancel: () -> Unit) {
        if (tracking) onCancel()
        reset()
    }

    private fun reset() {
        tracking = false
        dragging = false
        direction = null
        tapCandidate = false
        sampler.clear()
    }

    private fun netDx(dir: TurnDirection, dx: Float): Float =
        if (dir == TurnDirection.NEXT) -dx else dx
}
