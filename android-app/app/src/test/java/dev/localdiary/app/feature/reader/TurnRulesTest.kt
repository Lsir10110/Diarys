package dev.localdiary.app.feature.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnRulesTest {
    @Test
    fun directionLockRequiresHorizontalMovementBeyondSlopAndRatio() {
        assertEquals(TurnDirection.NEXT, TurnRules.directionFor(dx = -100f, dy = 10f, touchSlop = 8f))
        assertEquals(TurnDirection.PREVIOUS, TurnRules.directionFor(dx = 100f, dy = -10f, touchSlop = 8f))
        assertNull(TurnRules.directionFor(dx = 7f, dy = 0f, touchSlop = 8f))
        assertNull(TurnRules.directionFor(dx = -100f, dy = 100f, touchSlop = 8f))
        assertNull(TurnRules.directionFor(dx = -100f, dy = 84f, touchSlop = 8f))
    }

    @Test
    fun progressNormalizesByDragFractionAndClampsAtBoundaries() {
        assertEquals(1f, TurnRules.progressFor(820f, 1000f, atBoundary = false), 0.0001f)
        assertEquals(0.5f, TurnRules.progressFor(410f, 1000f, atBoundary = false), 0.0001f)
        assertEquals(0f, TurnRules.progressFor(-100f, 1000f, atBoundary = false), 0.0001f)
        assertEquals(0.12f, TurnRules.progressFor(820f, 1000f, atBoundary = true), 0.0001f)
        assertEquals(0f, TurnRules.progressFor(100f, 0f, atBoundary = false), 0.0001f)
    }

    @Test
    fun decisionMatrixMatchesDocumentedThresholds() {
        assertEquals(TurnOutcome.BOUNCE, TurnRules.decide(0.37f, 0f))
        assertEquals(TurnOutcome.COMMIT, TurnRules.decide(0.38f, 0f))
        assertEquals(TurnOutcome.COMMIT, TurnRules.decide(0.12f, 900f))
        assertEquals(TurnOutcome.BOUNCE, TurnRules.decide(0.65f, -800f))
        assertEquals(TurnOutcome.BOUNCE, TurnRules.decide(0.05f, 900f))
        assertEquals(TurnOutcome.COMMIT, TurnRules.decide(0.06f, 850f))
        assertEquals(TurnOutcome.BOUNCE, TurnRules.decide(0.10f, 849f))
        assertEquals(TurnOutcome.COMMIT, TurnRules.decide(0.38f, -700f))
        assertEquals(TurnOutcome.BOUNCE, TurnRules.decide(0.90f, 2000f, atBoundary = true))
        assertEquals(
            TurnOutcome.CANCEL,
            TurnRules.decide(0.94f, 0f, cancelled = true),
        )
    }

    @Test
    fun settleDurationUsesSqrtRemainingFractionAndTempoClamp() {
        assertEquals(0, TurnRules.settleDurationMs(1f, reducedMotion = true))
        assertEquals(420, TurnRules.settleDurationMs(1f, reducedMotion = false))
        assertEquals(210, TurnRules.settleDurationMs(0.25f, reducedMotion = false))
        assertEquals(120, TurnRules.settleDurationMs(0f, reducedMotion = false))
        assertEquals(315, TurnRules.settleDurationMs(1f, reducedMotion = false, tempo = 0.75f))
        assertEquals(460, TurnRules.settleDurationMs(1f, reducedMotion = false, tempo = 1.25f))
    }

    @Test
    fun tapZonesSplitAtThirtyPercentFromEachEdge() {
        assertEquals(TapZone.LEFT, TurnRules.tapZone(299f, 1000f))
        assertEquals(TapZone.MIDDLE, TurnRules.tapZone(300f, 1000f))
        assertEquals(TapZone.MIDDLE, TurnRules.tapZone(700f, 1000f))
        assertEquals(TapZone.RIGHT, TurnRules.tapZone(701f, 1000f))
        assertEquals(TapZone.LEFT, TurnRules.tapZone(-10f, 1000f))
        assertEquals(TapZone.RIGHT, TurnRules.tapZone(1200f, 1000f))
    }

    @Test
    fun velocitySamplerUsesOnlyRecentWindowAndHonorsReversal() {
        val sampler = VelocitySampler()
        sampler.add(0L, 0f)
        sampler.add(50L, 50f)
        sampler.add(100L, 100f)
        assertEquals(1000f, sampler.velocityPxPerSec(100L), 0.001f)

        sampler.clear()
        sampler.add(0L, 100f)
        sampler.add(50L, 50f)
        sampler.add(100L, 0f)
        assertEquals(-1000f, sampler.velocityPxPerSec(100L), 0.001f)

        sampler.clear()
        sampler.add(0L, 0f)
        sampler.add(200L, 200f)
        sampler.add(250L, 250f)
        sampler.add(300L, 300f)
        assertEquals(1000f, sampler.velocityPxPerSec(300L), 0.001f)

        sampler.clear()
        sampler.add(0L, 0f)
        sampler.add(50L, 50f)
        assertEquals(0f, sampler.velocityPxPerSec(200L), 0.001f)

        sampler.clear()
        sampler.add(0L, 0f)
        sampler.add(50L, 50f)
        sampler.add(250L, 50f)
        assertEquals(0f, sampler.velocityPxPerSec(250L), 0.001f)
    }

    @Test
    fun gestureTrackerLocksDirectionThenReportsCommit() {
        val tracker = TurnGestureTracker(touchSlopPx = 8f)
        var began: TurnDirection? = null
        var progress = -1f
        var cancelled = false
        tracker.onDown(500f, 500f)
        val consumed = tracker.onMove(
            x = 200f,
            y = 500f,
            eventTimeMs = 0L,
            pointerCount = 1,
            widthPx = 1000f,
            atBoundary = { false },
            onBegin = { began = it },
            onUpdate = { progress = it },
            onCancel = { cancelled = true },
        )
        assertTrue(consumed)
        assertEquals(TurnDirection.NEXT, began)
        assertTrue(progress > 0f)
        assertTrue(!cancelled)

        var outcome: TurnOutcome? = null
        tracker.onUp(
            x = 100f,
            y = 500f,
            eventTimeMs = 100L,
            pointerCount = 1,
            widthPx = 1000f,
            density = 1f,
            atBoundary = { false },
            onRelease = { result, _ -> outcome = result },
            onTap = { error("tap should not fire") },
            onCancel = { cancelled = true },
        )
        assertEquals(TurnOutcome.COMMIT, outcome)
    }

    @Test
    fun gestureTrackerDoesNotSwallowVerticalOrAmbiguousMovement() {
        val tracker = TurnGestureTracker(touchSlopPx = 8f)
        var cancelled = false
        tracker.onDown(500f, 500f)
        val consumed = tracker.onMove(
            x = 500f,
            y = 700f,
            eventTimeMs = 0L,
            pointerCount = 1,
            widthPx = 1000f,
            atBoundary = { false },
            onBegin = { error("vertical movement must not begin a turn") },
            onUpdate = { error("vertical movement must not update progress") },
            onCancel = { cancelled = true },
        )
        assertTrue(!consumed)
        assertTrue(cancelled)
    }

    @Test
    fun gestureTrackerTapsEdgesAndMiddleAndCancelsMultiTouch() {
        val tracker = TurnGestureTracker(touchSlopPx = 8f)
        var zone: TapZone? = null
        tracker.onDown(900f, 100f)
        tracker.onUp(
            x = 901f,
            y = 100f,
            eventTimeMs = 20L,
            pointerCount = 1,
            widthPx = 1000f,
            density = 1f,
            atBoundary = { false },
            onRelease = { _, _ -> error("tap should not release a drag") },
            onTap = { zone = it },
            onCancel = { error("tap should not cancel") },
        )
        assertEquals(TapZone.RIGHT, zone)

        zone = null
        tracker.onDown(500f, 100f)
        tracker.onUp(
            x = 500f,
            y = 100f,
            eventTimeMs = 20L,
            pointerCount = 1,
            widthPx = 1000f,
            density = 1f,
            atBoundary = { false },
            onRelease = { _, _ -> error("tap should not release a drag") },
            onTap = { zone = it },
            onCancel = { error("tap should not cancel") },
        )
        assertEquals(TapZone.MIDDLE, zone)

        var cancelled = false
        tracker.onDown(500f, 100f)
        assertTrue(
            tracker.onMove(
                x = 300f,
                y = 100f,
                eventTimeMs = 0L,
                pointerCount = 2,
                widthPx = 1000f,
                atBoundary = { false },
                onBegin = { error("multi-touch must not begin a turn") },
                onUpdate = { error("multi-touch must not update progress") },
                onCancel = { cancelled = true },
            ),
        )
        assertTrue(cancelled)
    }

    @Test
    fun gestureTrackerDampsBoundaryAndBounces() {
        val tracker = TurnGestureTracker(touchSlopPx = 8f)
        var progress = -1f
        tracker.onDown(500f, 500f)
        tracker.onMove(
            x = 0f,
            y = 500f,
            eventTimeMs = 0L,
            pointerCount = 1,
            widthPx = 1000f,
            atBoundary = { true },
            onBegin = {},
            onUpdate = { progress = it },
            onCancel = { error("boundary drag must not cancel") },
        )
        assertTrue(progress in 0f..0.12f)

        var outcome: TurnOutcome? = null
        tracker.onUp(
            x = 0f,
            y = 500f,
            eventTimeMs = 100L,
            pointerCount = 1,
            widthPx = 1000f,
            density = 1f,
            atBoundary = { true },
            onRelease = { result, _ -> outcome = result },
            onTap = { error("boundary drag must not tap") },
            onCancel = { error("boundary drag must not cancel") },
        )
        assertEquals(TurnOutcome.BOUNCE, outcome)
    }
}
