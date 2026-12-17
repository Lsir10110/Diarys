package dev.localdiary.app.feature

import android.content.Context
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.core.WriteGate
import dev.localdiary.app.data.backup.BackupManager
import dev.localdiary.app.data.backup.BackupPreferences
import dev.localdiary.app.data.backup.ContentResolverDocuments
import dev.localdiary.app.data.backup.TxtManager
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.files.AssetStore
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.feature.editor.EditorSessions
import java.io.File

internal fun testBackupManager(
    context: Context,
    db: DiaryDb,
    clock: ClockProvider,
    sessions: EditorSessions,
): BackupManager {
    val root = File(context.cacheDir, "backup-test-" + System.nanoTime())
    return BackupManager(
        context,
        db,
        clock,
        WriteGate(),
        AssetStore(File(root, "files"), File(root, "cache")),
        sessions,
        BackupPreferences(context),
    )
}

internal fun testTxtManager(
    context: Context,
    clock: ClockProvider,
    repository: DiaryRepository,
): TxtManager = TxtManager(clock, repository, ContentResolverDocuments(context.contentResolver))
