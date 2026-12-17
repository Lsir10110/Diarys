package dev.localdiary.app.feature.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderTurnModelTest {
    @Test
    fun virtualSlotsMapChapterPagesAndBothBoundaries() {
        assertEquals(7, ReaderTurnModel.virtualCount(5))
        assertEquals(3, ReaderTurnModel.virtualCount(1))
        assertEquals(1, ReaderTurnModel.virtualIndex(0))
        assertEquals(5, ReaderTurnModel.virtualIndex(4))
        assertEquals(0, ReaderTurnModel.chapterPageIndex(1, 5))
        assertEquals(4, ReaderTurnModel.chapterPageIndex(5, 5))
        assertNull(ReaderTurnModel.chapterPageIndex(0, 5))
        assertNull(ReaderTurnModel.chapterPageIndex(6, 5))
    }

    @Test
    fun boundariesAreTheOuterSlotsOnly() {
        assertTrue(ReaderTurnModel.isPreviousBoundary(0))
        assertTrue(ReaderTurnModel.isPreviousBoundary(-1))
        assertFalse(ReaderTurnModel.isPreviousBoundary(1))
        assertTrue(ReaderTurnModel.isNextBoundary(6, 5))
        assertTrue(ReaderTurnModel.isNextBoundary(7, 5))
        assertFalse(ReaderTurnModel.isNextBoundary(5, 5))
        assertTrue(ReaderTurnModel.isBoundary(0, 5))
        assertTrue(ReaderTurnModel.isBoundary(6, 5))
        assertFalse(ReaderTurnModel.isBoundary(1, 5))
        assertFalse(ReaderTurnModel.isBoundary(5, 5))
    }

    @Test
    fun initialVirtualIndexClampsIntoTheChapter() {
        assertEquals(1, ReaderTurnModel.initialVirtualIndex(0, 5))
        assertEquals(5, ReaderTurnModel.initialVirtualIndex(4, 5))
        assertEquals(5, ReaderTurnModel.initialVirtualIndex(99, 5))
        assertEquals(1, ReaderTurnModel.initialVirtualIndex(-3, 5))
        // A chapter always has at least its title page.
        assertEquals(1, ReaderTurnModel.initialVirtualIndex(0, 0))
        assertEquals(1, ReaderTurnModel.initialVirtualIndex(-1, 0))
    }

    @Test
    fun frameBudgetDegradesAfterConsecutiveSlowFrames() {
        val budget = TurnFrameBudget(budgetMs = 20f, maxSlowFrames = 3)
        assertFalse(budget.onFrame(25f))
        assertFalse(budget.onFrame(25f))
        assertTrue(budget.onFrame(25f))
        assertTrue(budget.degraded)
        assertEquals(3, budget.slowFrames)
    }

    @Test
    fun frameBudgetResetsTheSlowCounterOnAFastFrame() {
        val budget = TurnFrameBudget(budgetMs = 20f, maxSlowFrames = 2)
        assertFalse(budget.onFrame(24f))
        assertFalse(budget.onFrame(16f))
        assertEquals(0, budget.slowFrames)
        assertFalse(budget.onFrame(24f))
        assertFalse(budget.degraded)
    }

    @Test
    fun degradedFrameBudgetStaysDegraded() {
        val budget = TurnFrameBudget(budgetMs = 20f, maxSlowFrames = 1)
        assertTrue(budget.onFrame(21f))
        assertTrue(budget.onFrame(5f))
        assertTrue(budget.degraded)
        budget.reset()
        assertFalse(budget.degraded)
        assertEquals(0, budget.slowFrames)
    }
}
