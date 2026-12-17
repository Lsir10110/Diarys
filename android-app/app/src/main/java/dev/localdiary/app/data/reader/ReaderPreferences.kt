package dev.localdiary.app.data.reader

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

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

/** Page settle tempo multiplier; values mirror the T03 turn constants. */
enum class ReaderTurnSpeed(val tempo: Float) {
    SLOW(1.25f),
    NORMAL(1.0f),
    FAST(0.75f);

    companion object {
        val options = listOf(SLOW, NORMAL, FAST)

        fun normalize(value: String?): ReaderTurnSpeed =
            entries.firstOrNull { it.name == value } ?: NORMAL
    }
}

interface ReaderPreferences {
    val fontScale: Flow<Float>
    val turnSpeed: Flow<ReaderTurnSpeed>

    /** User-requested reduced motion; the system animator scale is OR-ed at use time. */
    val reduceMotion: Flow<Boolean>

    /** True after a corrupt preference file was replaced with defaults; clear via [acknowledgePreferencesReset]. */
    val preferencesReset: Flow<Boolean>

    suspend fun setFontScale(scale: Float)

    suspend fun setTurnSpeed(speed: ReaderTurnSpeed)

    suspend fun setReduceMotion(enabled: Boolean)

    suspend fun acknowledgePreferencesReset()
}

class DataStoreReaderPreferences internal constructor(
    private val file: File,
) : ReaderPreferences {
    private val resetNotice = MutableStateFlow(false)
    private val store = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler {
            resetNotice.value = true
            emptyPreferences()
        },
        produceFile = { file },
    )

    constructor(context: Context) : this(context.applicationContext.preferencesDataStoreFile(FILE_NAME))

    private val data = store.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }

    override val fontScale: Flow<Float> = data.map { preferences ->
        ReaderFontScale.normalize(preferences[FONT_SCALE] ?: ReaderFontScale.NORMAL)
    }

    override val turnSpeed: Flow<ReaderTurnSpeed> = data.map { preferences ->
        ReaderTurnSpeed.normalize(preferences[TURN_SPEED])
    }

    override val reduceMotion: Flow<Boolean> = data.map { preferences ->
        preferences[REDUCE_MOTION] ?: false
    }

    override val preferencesReset: StateFlow<Boolean> = resetNotice.asStateFlow()

    override suspend fun setFontScale(scale: Float) {
        val normalized = ReaderFontScale.normalize(scale)
        store.edit { it[FONT_SCALE] = normalized }
    }

    override suspend fun setTurnSpeed(speed: ReaderTurnSpeed) {
        store.edit { it[TURN_SPEED] = speed.name }
    }

    override suspend fun setReduceMotion(enabled: Boolean) {
        store.edit { it[REDUCE_MOTION] = enabled }
    }

    override suspend fun acknowledgePreferencesReset() {
        resetNotice.value = false
    }

    private companion object {
        const val FILE_NAME = "reader_preferences"
        val FONT_SCALE = floatPreferencesKey("font_scale")
        val TURN_SPEED = stringPreferencesKey("turn_speed")
        val REDUCE_MOTION = booleanPreferencesKey("reduce_motion")
    }
}

/** Test and preview preferences; production uses [DataStoreReaderPreferences]. */
class MemoryReaderPreferences(
    initial: Float = ReaderFontScale.NORMAL,
    initialTurnSpeed: ReaderTurnSpeed = ReaderTurnSpeed.NORMAL,
    initialReduceMotion: Boolean = false,
    initialResetNotice: Boolean = false,
) : ReaderPreferences {
    private val fontState = MutableStateFlow(ReaderFontScale.normalize(initial))
    private val speedState = MutableStateFlow(initialTurnSpeed)
    private val motionState = MutableStateFlow(initialReduceMotion)
    private val resetState = MutableStateFlow(initialResetNotice)

    override val fontScale: Flow<Float> = fontState
    override val turnSpeed: Flow<ReaderTurnSpeed> = speedState
    override val reduceMotion: Flow<Boolean> = motionState
    override val preferencesReset: Flow<Boolean> = resetState

    override suspend fun setFontScale(scale: Float) {
        fontState.value = ReaderFontScale.normalize(scale)
    }

    override suspend fun setTurnSpeed(speed: ReaderTurnSpeed) {
        speedState.value = speed
    }

    override suspend fun setReduceMotion(enabled: Boolean) {
        motionState.value = enabled
    }

    override suspend fun acknowledgePreferencesReset() {
        resetState.value = false
    }
}
