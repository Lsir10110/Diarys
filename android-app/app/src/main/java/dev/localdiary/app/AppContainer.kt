package dev.localdiary.app

import android.app.Application
import dev.localdiary.app.data.archive.ArchiveJobs
import dev.localdiary.app.data.backup.BackupManager
import dev.localdiary.app.data.backup.BackupPreferences
import dev.localdiary.app.data.backup.ContentResolverDocuments
import dev.localdiary.app.data.backup.DocumentAccess
import dev.localdiary.app.data.backup.TxtManager
import dev.localdiary.app.data.files.AssetStore
import dev.localdiary.app.data.reader.DataStoreReaderPreferences
import dev.localdiary.app.data.reader.ReaderPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.room.Room
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.core.SystemClockProvider
import dev.localdiary.app.core.WriteGate
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.db.MIGRATION_1_2
import dev.localdiary.app.data.db.MIGRATION_2_3
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.data.repo.RoomDiaryRepository

/**
 * Process-wide dependency graph shared by all screens and background image maintenance.
 */
class AppContainer(
    private val application: Application,
) {
    val editorSessions = dev.localdiary.app.feature.editor.EditorSessions()
    val clockProvider: ClockProvider = SystemClockProvider()
    val writeGate: WriteGate = WriteGate()

    val database: DiaryDb = Room.databaseBuilder(
        application,
        DiaryDb::class.java,
        DiaryDb.NAME,
    ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()

    val images = AssetStore(application.noBackupFilesDir, application.cacheDir)

    private val recoveryStarted = java.util.concurrent.atomic.AtomicBoolean(false)

    val databaseGate = dev.localdiary.app.core.DatabaseGate(
        open = {
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                database.openHelper.writableDatabase
            }
            startRecoveryOnce()
        },
    )

    private fun startRecoveryOnce() {
        if (!recoveryStarted.compareAndSet(false, true)) return
        editorSessions.scope.launch(Dispatchers.IO) {
            try {
                ArchiveJobs.recover(application)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Retry abandoned archive cleanup on the next launch, independently of image recovery.
            }
            delay(2000)
            try {
                images.recover(database, writeGate)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Do not touch any more files if the database or storage is unavailable.
            }
        }
    }

    val diaryRepository: DiaryRepository = RoomDiaryRepository(
        database = database,
        clockProvider = clockProvider,
        writeGate = writeGate,
        store = images,
    )

    val documents: DocumentAccess = ContentResolverDocuments(application.contentResolver)
    val backupPreferences = BackupPreferences(application)
    val backupManager = BackupManager(
        context = application,
        database = database,
        clockProvider = clockProvider,
        writeGate = writeGate,
        images = images,
        sessions = editorSessions,
        preferences = backupPreferences,
        documents = documents,
    )
    val txtManager = TxtManager(clockProvider, diaryRepository, documents)
    val readerPreferences: ReaderPreferences = DataStoreReaderPreferences(application)
}
