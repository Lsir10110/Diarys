package dev.localdiary.app

import android.app.Application
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.core.SystemClockProvider

/**
 * Manually constructed dependency graph. It stays process-wide and is created
 * by [DiaryApp]; later tasks add the database, repositories and the write gate.
 */
class AppContainer(
    @Suppress("UNUSED_PARAMETER") application: Application,
) {
    val clockProvider: ClockProvider = SystemClockProvider()
}
