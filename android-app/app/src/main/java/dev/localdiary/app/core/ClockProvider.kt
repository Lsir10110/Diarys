package dev.localdiary.app.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Single source of "now" for the app. Production uses the system clock;
 * tests and device checks can provide a fixed instant and zone.
 */
interface ClockProvider {
    fun now(): Instant

    fun zone(): ZoneId
}

class SystemClockProvider : ClockProvider {
    override fun now(): Instant = Instant.now()

    override fun zone(): ZoneId = ZoneId.systemDefault()
}

fun ClockProvider.today(): LocalDate = now().atZone(zone()).toLocalDate()
