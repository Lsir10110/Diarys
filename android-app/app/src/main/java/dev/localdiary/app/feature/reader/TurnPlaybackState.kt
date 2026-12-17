package dev.localdiary.app.feature.reader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.max

data class TurnUiState(
    val page: Int,
    val direction: TurnDirection? = null,
    val progress: Float = 0f,
    val settling: Boolean = false,
)

/**
 * Holds the confirmed page and the single in-flight turn progress. The page
 * index changes only when a commit animation finishes; cancels and bounces
 * restore the confirmed page.
 */
class TurnPlaybackState(
    initialPage: Int = 0,
    initialPageCount: Int = 1,
    private val onFrameMs: ((Float) -> Unit)? = null,
) {
    var pageCount by mutableIntStateOf(max(1, initialPageCount))
        private set

    var state by mutableStateOf(
        TurnUiState(page = initialPage.coerceIn(0, max(0, initialPageCount - 1))),
    )
        private set

    private var job: Job? = null

    fun updatePageCount(count: Int) {
        val safeCount = max(1, count)
        if (safeCount == pageCount) return
        job?.cancel()
        job = null
        pageCount = safeCount
        state = TurnUiState(state.page.coerceIn(0, pageCount - 1))
    }

    fun resetTo(page: Int) {
        job?.cancel()
        job = null
        state = TurnUiState(page.coerceIn(0, pageCount - 1))
    }

    fun atBoundary(direction: TurnDirection): Boolean = when (direction) {
        TurnDirection.NEXT -> state.page >= pageCount - 1
        TurnDirection.PREVIOUS -> state.page <= 0
    }

    fun beginDrag(direction: TurnDirection) {
        if (state.settling) return
        if (state.direction != null) return
        job?.cancel()
        job = null
        state = TurnUiState(page = state.page, direction = direction, progress = 0f, settling = false)
    }

    fun updateDrag(progress: Float) {
        if (state.settling) return
        if (state.direction == null) return
        state = state.copy(progress = progress.coerceIn(0f, 1f))
    }

    fun cancelGesture() {
        if (state.settling) return
        state = TurnUiState(page = state.page)
    }

    fun onSizeChanged() {
        job?.cancel()
        job = null
        state = TurnUiState(page = state.page.coerceIn(0, pageCount - 1))
    }

    fun cancelAnimation() {
        job?.cancel()
        job = null
        state = TurnUiState(page = state.page.coerceIn(0, pageCount - 1))
    }

    fun releaseDrag(
        outcome: TurnOutcome,
        reducedMotion: Boolean,
        tempo: Float,
        scope: CoroutineScope,
    ) {
        val current = state
        if (current.settling) return
        val direction = current.direction ?: return
        if (outcome == TurnOutcome.CANCEL) {
            state = TurnUiState(page = current.page)
            return
        }
        val from = current.progress.coerceIn(0f, 1f)
        val to = if (outcome == TurnOutcome.COMMIT) 1f else 0f
        state = current.copy(settling = true)
        job?.cancel()
        job = scope.launch {
            animateProgress(
                from = from,
                to = to,
                durationMs = TurnRules.settleDurationMs(
                    remainingFraction = kotlin.math.abs(to - from),
                    reducedMotion = reducedMotion,
                    tempo = tempo,
                ),
            )
            if (outcome == TurnOutcome.COMMIT) {
                val target = (current.page + direction.step).coerceIn(0, pageCount - 1)
                state = TurnUiState(page = target)
            } else {
                state = TurnUiState(page = current.page)
            }
        }
    }

    fun tapTurn(
        direction: TurnDirection,
        reducedMotion: Boolean,
        tempo: Float,
        scope: CoroutineScope,
    ) {
        val current = state
        if (current.settling) return
        if (current.direction != null) return
        if (atBoundary(direction)) return
        state = TurnUiState(
            page = current.page,
            direction = direction,
            progress = 0f,
            settling = true,
        )
        job?.cancel()
        job = scope.launch {
            animateProgress(
                from = 0f,
                to = 1f,
                durationMs = TurnRules.settleDurationMs(
                    remainingFraction = 1f,
                    reducedMotion = reducedMotion,
                    tempo = tempo,
                ),
            )
            val target = (current.page + direction.step).coerceIn(0, pageCount - 1)
            state = TurnUiState(page = target)
        }
    }

    /**
     * Automatic turn for the in-app benchmark. Preconditions: no gesture or
     * settle is already in flight. Returns false when there is no other page.
     */
    suspend fun autoTurn(reducedMotion: Boolean, tempo: Float = 1f): Boolean {
        val current = state
        if (current.settling || current.direction != null) return false
        if (pageCount <= 1) return false
        val direction = if (current.page >= pageCount - 1) {
            TurnDirection.PREVIOUS
        } else {
            TurnDirection.NEXT
        }
        if (atBoundary(direction)) return false
        state = TurnUiState(
            page = current.page,
            direction = direction,
            progress = 0f,
            settling = true,
        )
        animateProgress(
            from = 0f,
            to = 1f,
            durationMs = TurnRules.settleDurationMs(
                remainingFraction = 1f,
                reducedMotion = reducedMotion,
                tempo = tempo,
            ),
        )
        val target = (current.page + direction.step).coerceIn(0, pageCount - 1)
        state = TurnUiState(page = target)
        return true
    }

    private suspend fun animateProgress(
        from: Float,
        to: Float,
        durationMs: Int,
    ) {
        if (durationMs <= 0) {
            state = state.copy(progress = to)
            return
        }
        val startNanos = withFrameNanos { it }
        var previousNanos = startNanos
        while (true) {
            val nowNanos = withFrameNanos { it }
            onFrameMs?.invoke((nowNanos - previousNanos) / 1_000_000f)
            previousNanos = nowNanos
            val fraction = ((nowNanos - startNanos) / 1_000_000f / durationMs)
                .coerceIn(0f, 1f)
            val eased = 1f - (1f - fraction) * (1f - fraction)
            state = state.copy(progress = from + (to - from) * eased)
            if (fraction >= 1f) break
        }
    }
}
