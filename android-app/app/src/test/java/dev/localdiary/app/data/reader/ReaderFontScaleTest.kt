package dev.localdiary.app.data.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderFontScaleTest {
    @Test
    fun normalizeFallsBackToNearestStepAndRejectsNaN() {
        assertEquals(ReaderFontScale.SMALL, ReaderFontScale.normalize(0.95f))
        assertEquals(ReaderFontScale.NORMAL, ReaderFontScale.normalize(1.04f))
        assertEquals(ReaderFontScale.LARGE, ReaderFontScale.normalize(2f))
        assertEquals(ReaderFontScale.NORMAL, ReaderFontScale.normalize(Float.NaN))
    }

    @Test
    fun nextCyclesThroughAllSteps() {
        assertEquals(ReaderFontScale.NORMAL, ReaderFontScale.next(ReaderFontScale.SMALL))
        assertEquals(ReaderFontScale.LARGE, ReaderFontScale.next(ReaderFontScale.NORMAL))
        assertEquals(ReaderFontScale.SMALL, ReaderFontScale.next(ReaderFontScale.LARGE))
    }
}
