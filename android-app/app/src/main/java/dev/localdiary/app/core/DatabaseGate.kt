package dev.localdiary.app.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

sealed interface DatabaseGateState {
    data object Checking : DatabaseGateState
    data object Ready : DatabaseGateState
    data class Failed(val message: String?) : DatabaseGateState
}

/**
 * Opens the database before any screen can query it, so an unfinished migration
 * stays visible as an actionable error instead of crashing the first list query.
 */
class DatabaseGate(
    private val open: suspend () -> Unit,
) {
    private val _state = MutableStateFlow<DatabaseGateState>(DatabaseGateState.Checking)
    val state: StateFlow<DatabaseGateState> = _state.asStateFlow()
    private val generation = AtomicLong(0)

    suspend fun check() {
        val current = generation.incrementAndGet()
        _state.value = DatabaseGateState.Checking
        val next = try {
            open()
            DatabaseGateState.Ready
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DatabaseGateState.Failed(e.message)
        }
        if (generation.get() == current) {
            _state.value = next
        }
    }
}
