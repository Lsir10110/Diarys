package dev.localdiary.app.data.backup

import android.net.Uri
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.model.DraftSaveResult
import dev.localdiary.app.domain.model.DraftSnapshot
import dev.localdiary.app.domain.model.OpenDraftResult
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class TxtManager(
    private val clockProvider: ClockProvider,
    private val repository: DiaryRepository,
    private val documents: DocumentAccess,
) {
    fun defaultEntryName(): String {
        val local = clockProvider.now().atZone(clockProvider.zone()).toLocalDateTime()
        return TextExchange.entryFileName(local)
    }

    suspend fun import(uri: Uri): TxtImportResult {
        val body = try {
            withContext(Dispatchers.IO) {
                documents.openInput(uri).use { TextExchange.parseImport(it) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: TextExchange.Rejected) {
            return TxtImportResult.Failed(e.failure.toTxtFailure())
        } catch (e: IOException) {
            return TxtImportResult.Failed(TxtFailure.IO)
        } catch (e: SecurityException) {
            return TxtImportResult.Failed(TxtFailure.IO)
        }
        val displayName = try {
            withContext(Dispatchers.IO) { documents.displayName(uri) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val today = clockProvider.now().atZone(clockProvider.zone()).toLocalDate()
        val opened = try {
            repository.openDraft(null, today)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return TxtImportResult.Failed(TxtFailure.STORAGE)
        }
        val draft = (opened as? OpenDraftResult.Ready)?.draft
            ?: return TxtImportResult.Failed(TxtFailure.STORAGE)
        val snapshot = DraftSnapshot(
            title = TextExchange.titleFromFileName(displayName),
            body = body,
            diaryDate = draft.diaryDate,
            minute = draft.minute,
            zoneId = draft.zoneId,
            draftOf = null,
            baseRevision = null,
            mood = null,
            place = null,
            tags = emptyList(),
            images = emptyList(),
        )
        val saved = try {
            repository.flushDraft(draft.id, draft.revision, snapshot)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return TxtImportResult.Failed(TxtFailure.STORAGE)
        }
        return if (saved is DraftSaveResult.Success) {
            TxtImportResult.Success(draft.id)
        } else {
            TxtImportResult.Failed(TxtFailure.STORAGE)
        }
    }

    suspend fun export(uri: Uri, body: String): TxtExportResult {
        if (body.isEmpty()) return TxtExportResult.Empty
        val bytes = TextExchange.encodeBody(body)
        return try {
            withContext(Dispatchers.IO) {
                documents.openOutput(uri).use { output ->
                    output.write(bytes)
                    output.flush()
                }
            }
            TxtExportResult.Success
        } catch (e: CancellationException) {
            deleteQuietly(uri)
            throw e
        } catch (_: Exception) {
            TxtExportResult.Failed(partialDeleteFailed = !deleteQuietly(uri))
        }
    }

    private suspend fun deleteQuietly(uri: Uri): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        try {
            documents.delete(uri)
        } catch (_: Exception) {
            false
        }
    }

    private fun TextExchange.Failure.toTxtFailure(): TxtFailure = when (this) {
        TextExchange.Failure.TOO_LARGE -> TxtFailure.TOO_LARGE
        TextExchange.Failure.INVALID_ENCODING -> TxtFailure.INVALID_ENCODING
        TextExchange.Failure.EMPTY -> TxtFailure.EMPTY
        TextExchange.Failure.TOO_LONG -> TxtFailure.TOO_LONG
        TextExchange.Failure.INVALID_CHARACTERS -> TxtFailure.INVALID_CHARACTERS
    }
}
