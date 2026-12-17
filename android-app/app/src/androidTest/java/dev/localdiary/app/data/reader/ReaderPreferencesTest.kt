package dev.localdiary.app.data.reader

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderPreferencesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun newFile(): File {
        val dir = File(context.cacheDir, "prefs-test-${UUID.randomUUID()}").apply { mkdirs() }
        return File(dir, "reader_preferences.preferences_pb")
    }

    @Test
    fun defaultsAndValuesRoundTrip() = runBlocking {
        val prefs = DataStoreReaderPreferences(newFile())
        assertEquals(ReaderFontScale.NORMAL, prefs.fontScale.first())
        assertEquals(ReaderTurnSpeed.NORMAL, prefs.turnSpeed.first())
        assertFalse(prefs.reduceMotion.first())
        assertFalse(prefs.preferencesReset.first())

        prefs.setFontScale(ReaderFontScale.LARGE)
        prefs.setTurnSpeed(ReaderTurnSpeed.FAST)
        prefs.setReduceMotion(true)

        assertEquals(ReaderFontScale.LARGE, prefs.fontScale.first())
        assertEquals(ReaderTurnSpeed.FAST, prefs.turnSpeed.first())
        assertTrue(prefs.reduceMotion.first())
    }

    @Test
    fun corruptFileResetsToDefaultsAndRaisesNotice() = runBlocking {
        val file = newFile()
        // Truncated length-delimited field: protobuf parsing fails, so DataStore reports corruption.
        file.writeBytes(byteArrayOf(0x0a, 0x10, 0x01))
        val prefs = DataStoreReaderPreferences(file)

        assertEquals(ReaderFontScale.NORMAL, prefs.fontScale.first())
        assertEquals(ReaderTurnSpeed.NORMAL, prefs.turnSpeed.first())
        assertFalse(prefs.reduceMotion.first())
        assertTrue(prefs.preferencesReset.first())

        prefs.acknowledgePreferencesReset()
        assertFalse(prefs.preferencesReset.first())
    }
}
