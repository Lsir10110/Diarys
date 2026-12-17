package dev.localdiary.app.feature.data

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.data.backup.BackupCheckResult
import dev.localdiary.app.data.backup.BackupExportResult
import dev.localdiary.app.data.backup.BackupFailure
import dev.localdiary.app.data.backup.BackupManager
import dev.localdiary.app.data.backup.BackupProgress
import dev.localdiary.app.data.backup.BackupProgressPhase
import dev.localdiary.app.data.backup.BackupSummary
import dev.localdiary.app.data.backup.BackupUsageInfo
import dev.localdiary.app.data.backup.RestoreBackupResult
import dev.localdiary.app.data.backup.RestorePreview
import dev.localdiary.app.data.backup.TextExchange
import dev.localdiary.app.data.backup.TxtFailure
import dev.localdiary.app.data.backup.TxtImportResult
import dev.localdiary.app.data.backup.TxtExportResult
import dev.localdiary.app.data.backup.TxtManager
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DataJobKind { EXPORT, CHECK, IMPORT, RESTORE }

enum class DataJobPhase { PREPARING, WRITING, VERIFYING, CHECKING, IMPORTING, RESTORING, CANCELLING }

data class DataJob(
    val kind: DataJobKind,
    val phase: DataJobPhase,
    val done: Long = 0,
    val total: Long = 0,
    val cancelRequested: Boolean = false,
    val cancelAllowed: Boolean = true,
)

sealed interface DataOutcome {
    data class ExportSuccess(val summary: BackupSummary) : DataOutcome
    data object ExportUnverified : DataOutcome
    data class ExportFailed(val reason: BackupFailure, val partialLeft: Boolean) : DataOutcome
    data class ExportCancelled(val partialLeft: Boolean) : DataOutcome
    data class CheckSuccess(val summary: BackupSummary) : DataOutcome
    data class CheckFailed(val reason: BackupFailure) : DataOutcome
    data class ImportFailed(val reason: TxtFailure) : DataOutcome
    data class RestoreBlocked(
        val summary: BackupSummary,
        val archiveBytes: Long,
        val reason: BackupFailure,
    ) : DataOutcome
    data class RestoreFailed(val reason: BackupFailure) : DataOutcome
}

data class DataManagementUiState(
    val usage: BackupUsageInfo? = null,
    val lastVerifiedMs: Long? = null,
    val job: DataJob? = null,
    val outcome: DataOutcome? = null,
    val draftToOpen: String? = null,
    val restorePreview: RestorePreview? = null,
    val restoreCompleted: BackupSummary? = null,
)

class DataManagementViewModel(
    private val backupManager: BackupManager,
    private val txtManager: TxtManager,
    private val clockProvider: ClockProvider,
) : ViewModel() {
    private val _state = MutableStateFlow(DataManagementUiState())
    val state: StateFlow<DataManagementUiState> = _state.asStateFlow()
    private var activeJob: Job? = null
    @Volatile private var previewDecision: CompletableDeferred<Boolean>? = null

    init {
        viewModelScope.launch {
            backupManager.lastVerifiedMs.collect { ms ->
                _state.update { it.copy(lastVerifiedMs = ms) }
            }
        }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val usage = try {
                backupManager.usage()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (usage != null) _state.update { it.copy(usage = usage) }
        }
    }

    fun defaultBackupName(): String = TextExchange.backupFileName(
        clockProvider.now().atZone(clockProvider.zone()).toLocalDateTime(),
    )

    fun defaultEntryName(): String = txtManager.defaultEntryName()

    fun dismissOutcome() { _state.update { it.copy(outcome = null) } }

    fun consumeDraftToOpen() { _state.update { it.copy(draftToOpen = null) } }

    fun consumeRestoreCompleted() { _state.update { it.copy(restoreCompleted = null) } }

    fun exportBackup(uri: Uri) {
        if (activeJob?.isActive == true) return
        _state.update { it.copy(outcome = null, job = DataJob(DataJobKind.EXPORT, DataJobPhase.PREPARING)) }
        activeJob = viewModelScope.launch {
            try {
                val result = backupManager.exportBackup(uri) { progress ->
                    _state.update { current ->
                        val job = current.job ?: return@update current
                        current.copy(
                            job = job.copy(
                                phase = progress.phase.toJobPhase(),
                                done = progress.done,
                                total = progress.total,
                            ),
                        )
                    }
                }
                _state.update {
                    it.copy(
                        job = null,
                        outcome = when (result) {
                            is BackupExportResult.Success -> DataOutcome.ExportSuccess(result.summary)
                            BackupExportResult.ExportedUnverified -> DataOutcome.ExportUnverified
                            is BackupExportResult.Failed -> DataOutcome.ExportFailed(
                                result.reason,
                                result.partialDeleteFailed,
                            )
                            is BackupExportResult.Cancelled -> DataOutcome.ExportCancelled(result.partialDeleteFailed)
                        },
                    )
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(job = null, outcome = DataOutcome.ExportCancelled(partialLeft = false)) }
            } finally {
                activeJob = null
                refresh()
            }
        }
    }

    fun checkBackup(uri: Uri) {
        if (activeJob?.isActive == true) return
        _state.update { it.copy(outcome = null, job = DataJob(DataJobKind.CHECK, DataJobPhase.CHECKING)) }
        activeJob = viewModelScope.launch {
            try {
                val result = backupManager.checkBackup(uri) { progress ->
                    _state.update { current ->
                        val job = current.job ?: return@update current
                        current.copy(job = job.copy(phase = progress.phase.toJobPhase(), done = progress.done, total = progress.total))
                    }
                }
                _state.update {
                    it.copy(
                        job = null,
                        outcome = when (result) {
                            is BackupCheckResult.Valid -> DataOutcome.CheckSuccess(result.summary)
                            is BackupCheckResult.Invalid -> DataOutcome.CheckFailed(result.reason)
                            is BackupCheckResult.Failed -> DataOutcome.CheckFailed(result.reason)
                        },
                    )
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(job = null) }
            } catch (_: Exception) {
                _state.update { it.copy(job = null, outcome = DataOutcome.CheckFailed(BackupFailure.UNKNOWN)) }
            } finally {
                activeJob = null
            }
        }
    }

    fun importTxt(uri: Uri) {
        if (activeJob?.isActive == true) return
        _state.update { it.copy(outcome = null, job = DataJob(DataJobKind.IMPORT, DataJobPhase.IMPORTING)) }
        activeJob = viewModelScope.launch {
            try {
                when (val result = txtManager.import(uri)) {
                    is TxtImportResult.Success -> _state.update {
                        it.copy(job = null, outcome = null, draftToOpen = result.draftId)
                    }
                    is TxtImportResult.Failed -> _state.update {
                        it.copy(job = null, outcome = DataOutcome.ImportFailed(result.failure))
                    }
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(job = null) }
            } catch (_: Exception) {
                _state.update { it.copy(job = null, outcome = DataOutcome.ImportFailed(TxtFailure.STORAGE)) }
            } finally {
                activeJob = null
                refresh()
            }
        }
    }

    fun restoreBackup(uri: Uri) {
        if (activeJob?.isActive == true) return
        _state.update {
            it.copy(
                outcome = null,
                restorePreview = null,
                job = DataJob(DataJobKind.RESTORE, DataJobPhase.CHECKING),
            )
        }
        activeJob = viewModelScope.launch {
            try {
                val result = backupManager.restoreBackup(
                    uri = uri,
                    onProgress = { progress ->
                        _state.update { current ->
                            val job = current.job ?: return@update current
                            current.copy(
                                job = job.copy(
                                    phase = progress.phase.toJobPhase(),
                                    done = progress.done,
                                    total = progress.total,
                                ),
                            )
                        }
                    },
                    onPreview = { preview ->
                        val deferred = CompletableDeferred<Boolean>()
                        previewDecision = deferred
                        _state.update {
                            it.copy(
                                restorePreview = preview,
                                job = it.job?.copy(phase = DataJobPhase.CHECKING),
                            )
                        }
                        try {
                            deferred.await()
                        } finally {
                            if (previewDecision === deferred) previewDecision = null
                        }
                    },
                )
                _state.update { current ->
                    when (result) {
                        is RestoreBackupResult.Success -> current.copy(
                            job = null,
                            restorePreview = null,
                            restoreCompleted = result.summary,
                        )
                        is RestoreBackupResult.Blocked -> current.copy(
                            job = null,
                            restorePreview = null,
                            outcome = DataOutcome.RestoreBlocked(
                                result.summary,
                                result.archiveBytes,
                                result.reason,
                            ),
                        )
                        is RestoreBackupResult.Failed -> current.copy(
                            job = null,
                            restorePreview = null,
                            outcome = DataOutcome.RestoreFailed(result.reason),
                        )
                        RestoreBackupResult.Cancelled -> current.copy(
                            job = null,
                            restorePreview = null,
                        )
                    }
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(job = null, restorePreview = null) }
            } catch (_: Exception) {
                _state.update {
                    it.copy(
                        job = null,
                        restorePreview = null,
                        outcome = DataOutcome.RestoreFailed(BackupFailure.UNKNOWN),
                    )
                }
            } finally {
                activeJob = null
                refresh()
            }
        }
    }

    fun respondRestorePreview(confirm: Boolean) {
        val deferred = previewDecision ?: return
        previewDecision = null
        if (confirm) {
            _state.update {
                it.copy(
                    restorePreview = null,
                    job = it.job?.copy(
                        phase = DataJobPhase.RESTORING,
                        cancelAllowed = false,
                        done = 0,
                        total = 0,
                    ),
                )
            }
        } else {
            _state.update { it.copy(restorePreview = null) }
        }
        deferred.complete(confirm)
    }

    fun cancel() {
        if (previewDecision != null) {
            respondRestorePreview(false)
            return
        }
        val job = activeJob ?: return
        if (_state.value.job?.cancelAllowed == false) return
        _state.update { current ->
            if (current.job == null || !current.job.cancelAllowed) current
            else current.copy(job = current.job.copy(phase = DataJobPhase.CANCELLING, cancelRequested = true))
        }
        job.cancel()
    }

    /** Leaving the data screen cancels the running job; cleanup inside managers uses NonCancellable. */
    fun onStop() {
        if (previewDecision != null) {
            respondRestorePreview(false)
            return
        }
        if (activeJob?.isActive == true) cancel()
    }

    private fun BackupProgressPhase.toJobPhase(): DataJobPhase = when (this) {
        BackupProgressPhase.PREPARING -> DataJobPhase.PREPARING
        BackupProgressPhase.WRITING -> DataJobPhase.WRITING
        BackupProgressPhase.VERIFYING -> DataJobPhase.VERIFYING
        BackupProgressPhase.CHECKING -> DataJobPhase.CHECKING
        BackupProgressPhase.RESTORING -> DataJobPhase.RESTORING
    }

    companion object {
        fun factory(
            backupManager: BackupManager,
            txtManager: TxtManager,
            clockProvider: ClockProvider,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return DataManagementViewModel(backupManager, txtManager, clockProvider) as T
            }
        }
    }
}
