package dev.localdiary.app.data.reader

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.readerDataStore by preferencesDataStore(name = "reader_preferences")

object ReaderFontScale {
    const val SMALL = 0.9f
    const val NORMAL = 1.0f
    const val LARGE = 1.15f
    val steps = listOf(SMALL, NORMAL, LARGE)

    fun normalize(value: Float): Float {
        if (value.isNaN()) return NORMAL
        return steps.minByOrNull { abs(it - value) } ?: NORMAL
    }

    fun next(current: Float): Float {
        val normalized = normalize(current)
        val index = steps.indexOf(normalized).coerceAtLeast(0)
        return steps[(index + 1) % steps.size]
    }
}

interface ReaderPreferences {
    val fontScale: Flow<Float>

    suspend fun setFontScale(scale: Float)
}

class DataStoreReaderPreferences(context: Context) : ReaderPreferences {
    private val store = context.readerDataStore

    override val fontScale: Flow<Float> = store.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { preferences ->
            ReaderFontScale.normalize(preferences[FONT_SCALE] ?: ReaderFontScale.NORMAL)
        }

    override suspend fun setFontScale(scale: Float) {
        val normalized = ReaderFontScale.normalize(scale)
        store.edit { it[FONT_SCALE] = normalized }
    }

    private companion object {
        val FONT_SCALE = floatPreferencesKey("font_scale")
    }
}

/** Test and preview preferences; production uses [DataStoreReaderPreferences]. */
class MemoryReaderPreferences(initial: Float = ReaderFontScale.NORMAL) : ReaderPreferences {
    private val state = MutableStateFlow(ReaderFontScale.normalize(initial))
    override val fontScale: Flow<Float> = state

    override suspend fun setFontScale(scale: Float) {
        state.value = ReaderFontScale.normalize(scale)
    }
}
