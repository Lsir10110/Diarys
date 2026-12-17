package dev.localdiary.app.data.reader

import dev.localdiary.app.feature.reader.TurnRules
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderTurnSpeedTest {
    @Test
    fun normalizeFallsBackForMissingOrUnknownValue() {
        assertEquals(ReaderTurnSpeed.NORMAL, ReaderTurnSpeed.normalize(null))
        assertEquals(ReaderTurnSpeed.NORMAL, ReaderTurnSpeed.normalize("BOGUS"))
        assertEquals(ReaderTurnSpeed.NORMAL, ReaderTurnSpeed.normalize(""))
        assertEquals(ReaderTurnSpeed.SLOW, ReaderTurnSpeed.normalize("SLOW"))
        assertEquals(ReaderTurnSpeed.FAST, ReaderTurnSpeed.normalize("FAST"))
    }

    @Test
    fun optionsOrderAndTempoMatchTurnConstants() {
        assertEquals(
            listOf(ReaderTurnSpeed.SLOW, ReaderTurnSpeed.NORMAL, ReaderTurnSpeed.FAST),
            ReaderTurnSpeed.options,
        )
        assertEquals(TurnRules.SLOW_TEMPO, ReaderTurnSpeed.SLOW.tempo, 0f)
        assertEquals(1f, ReaderTurnSpeed.NORMAL.tempo, 0f)
        assertEquals(TurnRules.LIGHT_TEMPO, ReaderTurnSpeed.FAST.tempo, 0f)
    }
}
