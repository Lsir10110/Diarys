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
import dev.localdiary.app.data.backup.TextExchange
import dev.localdiary.app.data.backup.TxtFailure
import dev.localdiary.app.data.backup.TxtImportResult
import dev.localdiary.app.data.backup.TxtExportResult
import dev.localdiary.app.data.backup.TxtManager
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DataJobKind { EXPORT, CHECK, IMPORT }

enum class DataJobPhase { PREPARING, WRITING, VERIFYING, CHECKING, IMPORTING, CANCELLING }

data class DataJob(
    val kind: DataJobKind,
    val phase: DataJobPhase,
    val done: Long = 0,
    val total: Long = 0,
    val cancelRequested: Boolean = false,
)

sealed interface DataOutcome {
    data class ExportSuccess(val summary: BackupSummary) : DataOutcome
    data object ExportUnverified : DataOutcome
    data class ExportFailed(val reason: BackupFailure, val partialLeft: Boolean) : DataOutcome
    data class ExportCancelled(val partialLeft: Boolean) : DataOutcome
    data class CheckSuccess(val summary: BackupSummary) : DataOutcome
    data class CheckFailed(val reason: BackupFailure) : DataOutcome
    data class ImportFailed(val reason: TxtFailure) : DataOutcome
}

data class DataManagementUiState(
    val usage: BackupUsageInfo? = null,
    val lastVerifiedMs: Long? = null,
    val job: DataJob? = null,
    val outcome: DataOutcome? = null,
    val draftToOpen: String? = null,
)

class DataManagementViewModel(
    private val backupManager: BackupManager,
    private val txtManager: TxtManager,
    private val clockProvider: ClockProvider,
) : ViewModel() {
    private val _state = MutableStateFlow(DataManagementUiState())
    val state: StateFlow<DataManagementUiState> = _state.asStateFlow()
    private var activeJob: Job? = null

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

    fun cancel() {
        val job = activeJob ?: return
        _state.update { current ->
            if (current.job == null) current
            else current.copy(job = current.job.copy(phase = DataJobPhase.CANCELLING, cancelRequested = true))
        }
        job.cancel()
    }

    /** Leaving the data screen cancels the running job; cleanup inside managers uses NonCancellable. */
    fun onStop() {
        if (activeJob?.isActive == true) cancel()
    }

    private fun BackupProgressPhase.toJobPhase(): DataJobPhase = when (this) {
        BackupProgressPhase.PREPARING -> DataJobPhase.PREPARING
        BackupProgressPhase.WRITING -> DataJobPhase.WRITING
        BackupProgressPhase.VERIFYING -> DataJobPhase.VERIFYING
        BackupProgressPhase.CHECKING -> DataJobPhase.CHECKING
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
