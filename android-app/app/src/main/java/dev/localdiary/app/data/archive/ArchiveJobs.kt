package dev.localdiary.app.data.archive

import android.content.Context
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** In-process registry keeps startup cleanup from racing an active check or export. */
internal object ArchiveJobs {
    private val lock = Mutex()
    private val active = mutableSetOf<String>()
    private val name = Regex("archive-[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}")

    private fun staging(context: Context) = File(context.noBackupFilesDir, "staging")

    suspend fun recover(context: Context) = withContext(Dispatchers.IO) {
        lock.withLock {
            staging(context).listFiles().orEmpty().filter {
                it.name.matches(name) && it.name !in active
            }.forEach(::clear)
        }
    }

    // Job files are flat. Do not follow links or descend into unrelated subdirectories.
    private fun clear(dir: File) {
        if (Files.isSymbolicLink(dir.toPath()) || !dir.isDirectory) return
        dir.listFiles().orEmpty().forEach { it.delete() }
        dir.delete()
    }

    suspend fun <T> use(context: Context, action: suspend (File) -> T): T = withContext(Dispatchers.IO) {
        val dir = File(staging(context), "archive-" + UUID.randomUUID())
        lock.withLock {
            if (!dir.mkdirs()) throw IOException()
            active.add(dir.name)
        }
        try {
            action(dir)
        } finally {
            withContext(kotlinx.coroutines.NonCancellable) {
                lock.withLock {
                    active.remove(dir.name)
                    clear(dir)
                }
            }
        }
    }
}
