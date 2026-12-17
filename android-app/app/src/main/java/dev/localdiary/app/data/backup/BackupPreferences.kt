package dev.localdiary.app.data.backup

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.backupDataStore by preferencesDataStore(name = "backup_preferences")

/** Only a successfully reopened-and-validated backup is recorded here. */
class BackupPreferences(private val context: Context) {
    val lastVerifiedMs: Flow<Long?> = context.backupDataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { it[LAST_VERIFIED_MS] }

    suspend fun markVerified(ms: Long) {
        context.backupDataStore.edit { it[LAST_VERIFIED_MS] = ms }
    }

    private companion object {
        val LAST_VERIFIED_MS = longPreferencesKey("last_verified_backup_ms")
    }
}
