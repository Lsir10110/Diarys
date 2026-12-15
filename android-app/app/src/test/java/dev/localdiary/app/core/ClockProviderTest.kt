package dev.localdiary.app.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class ClockProviderTest {
    @Test
    fun todayUsesTheProvidersZone() {
        val instant = Instant.parse("2026-12-31T16:30:00Z")
        val provider = object : ClockProvider {
            override fun now(): Instant = instant
            override fun zone(): ZoneId = ZoneId.of("Asia/Shanghai")
        }

        assertEquals(LocalDate.of(2027, 1, 1), provider.today())
    }
}
