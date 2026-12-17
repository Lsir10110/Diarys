package dev.localdiary.app.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class DatabaseGateTest {
    @Test
    fun opensAndBecomesReady() = runTest {
        var opened = 0
        val gate = DatabaseGate { opened++ }

        assertEquals(DatabaseGateState.Checking, gate.state.value)
        gate.check()

        assertEquals(1, opened)
        assertEquals(DatabaseGateState.Ready, gate.state.value)
    }

    @Test
    fun failureKeepsErrorAndRetryCanRecover() = runTest {
        var attempt = 0
        val gate = DatabaseGate {
            attempt++
            if (attempt == 1) throw IllegalStateException("migration failed")
        }

        gate.check()
        assertEquals(DatabaseGateState.Failed("migration failed"), gate.state.value)

        gate.check()
        assertEquals(DatabaseGateState.Ready, gate.state.value)
    }

    @Test
    fun cancellationIsNotReportedAsFailure() = runTest {
        val gate = DatabaseGate { throw CancellationException("stop") }

        try {
            gate.check()
            fail("expected cancellation")
        } catch (e: CancellationException) {
            assertEquals("stop", e.message)
        }
        assertEquals(DatabaseGateState.Checking, gate.state.value)
    }
}
