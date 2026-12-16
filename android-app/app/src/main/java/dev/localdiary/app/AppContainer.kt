package dev.localdiary.app

import android.app.Application
import androidx.room.Room
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.core.SystemClockProvider
import dev.localdiary.app.core.WriteGate
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.db.MIGRATION_1_2
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.data.repo.RoomDiaryRepository

/**
 * Manually constructed dependency graph. It stays process-wide and is created
 * by [DiaryApp]; later tasks add repositories and the write gate.
 */
class AppContainer(
    application: Application,
) {
    val editorSessions = dev.localdiary.app.feature.editor.EditorSessions()
    val clockProvider: ClockProvider = SystemClockProvider()
    val writeGate: WriteGate = WriteGate()

    val database: DiaryDb = Room.databaseBuilder(
        application,
        DiaryDb::class.java,
        DiaryDb.NAME,
    ).addMigrations(MIGRATION_1_2).build()

    val diaryRepository: DiaryRepository = RoomDiaryRepository(
        database = database,
        clockProvider = clockProvider,
        writeGate = writeGate,
    )
}
