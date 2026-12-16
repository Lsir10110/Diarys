package dev.localdiary.app.feature.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.core.today
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.DiaryDates
import dev.localdiary.app.domain.EntryRules
import dev.localdiary.app.domain.model.EntryDraftInput
import dev.localdiary.app.domain.model.EntryField
import dev.localdiary.app.domain.model.EntryValidationError
import dev.localdiary.app.domain.model.EntryValidationResult
import dev.localdiary.app.domain.model.SaveEntryResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class EditorError {
    EMPTY,
    TITLE_TOO_LONG,
    TITLE_INVALID,
    BODY_TOO_LONG,
    BODY_INVALID,
    CONTENT_INVALID,
    INVALID_DATE,
    INVALID_TIME,
    MISSING,
    LOAD_FAILED,
    SAVE_FAILED,
    STALE_REVISION,
}

data class EditorUiState(
    val loading: Boolean = true,
    val missing: Boolean = false,
    val entryId: String? = null,
    val expectedRevision: Long? = null,
    val title: String = "",
    val body: String = "",
    val dateText: String = "",
    val timeText: String = "",
    val zoneId: String = "",
    val initialTitle: String = "",
    val initialBody: String = "",
    val initialDateText: String = "",
    val initialTimeText: String = "",
    val initialZoneId: String = "",
    val saving: Boolean = false,
    val error: EditorError? = null,
    val savedEntryId: String? = null,
) {
    val isDirty: Boolean
        get() = title != initialTitle ||
            body != initialBody ||
            dateText != initialDateText ||
            timeText != initialTimeText ||
            zoneId != initialZoneId
}

class EditorViewModel(
    private val repository: DiaryRepository,
    private val clockProvider: ClockProvider,
    private val entryId: String?,
    private val initialDate: String?,
) : ViewModel() {
    private val _state = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    init {
        if (entryId == null) {
            initializeNew()
        } else {
            loadEntry()
        }
    }

    private fun initializeNew() {
        val date = initialDate?.let(DiaryDates::parseDate) ?: clockProvider.today()
        val dateText = DiaryDates.formatDate(date)
        val timeText = DiaryDates.formatMinute(DiaryDates.defaultMinute(clockProvider))
        val zone = clockProvider.zone().id
        _state.value = EditorUiState(
            loading = false,
            title = "",
            body = "",
            dateText = dateText,
            timeText = timeText,
            zoneId = zone,
            initialTitle = "",
            initialBody = "",
            initialDateText = dateText,
            initialTimeText = timeText,
            initialZoneId = zone,
        )
    }

    private fun loadEntry() {
        val id = entryId ?: return
        _state.update { it.copy(loading = true, error = null, missing = false) }
        viewModelScope.launch {
            try {
                val entry = repository.getEntry(id)
                if (entry == null) {
                    _state.value = EditorUiState(
                        loading = false,
                        missing = true,
                        entryId = id,
                        error = EditorError.MISSING,
                    )
                    return@launch
                }
                val dateText = DiaryDates.formatDate(entry.diaryDate)
                val timeText = DiaryDates.formatMinute(entry.minute)
                _state.value = EditorUiState(
                    loading = false,
                    entryId = id,
                    expectedRevision = entry.revision,
                    title = entry.title,
                    body = entry.body,
                    dateText = dateText,
                    timeText = timeText,
                    zoneId = entry.zoneId,
                    initialTitle = entry.title,
                    initialBody = entry.body,
                    initialDateText = dateText,
                    initialTimeText = timeText,
                    initialZoneId = entry.zoneId,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(loading = false, error = EditorError.LOAD_FAILED) }
            }
        }
    }

    fun retryLoad() {
        if (entryId == null) {
            initializeNew()
        } else {
            loadEntry()
        }
    }

    fun onTitleChange(value: String) {
        if (_state.value.saving) return
        _state.update { it.copy(title = value, error = null) }
    }

    fun onBodyChange(value: String) {
        if (_state.value.saving) return
        _state.update { it.copy(body = value, error = null) }
    }

    fun onDateChange(value: String) {
        if (_state.value.saving) return
        _state.update {
            it.copy(
                dateText = value,
                zoneId = clockProvider.zone().id,
                error = null,
            )
        }
    }

    fun onTimeChange(value: String) {
        if (_state.value.saving) return
        _state.update { it.copy(timeText = value, error = null) }
    }

    fun save() {
        val snapshot = _state.value
        if (snapshot.saving || snapshot.loading || snapshot.missing ||
            snapshot.savedEntryId != null
        ) {
            return
        }
        val date = DiaryDates.parseDate(snapshot.dateText)
        if (date == null) {
            _state.update { it.copy(error = EditorError.INVALID_DATE) }
            return
        }
        val minute = DiaryDates.parseMinute(snapshot.timeText)
        if (minute == null) {
            _state.update { it.copy(error = EditorError.INVALID_TIME) }
            return
        }
        val draft = EntryDraftInput(
            title = snapshot.title,
            body = snapshot.body,
            diaryDate = date,
            minute = minute,
            zoneId = snapshot.zoneId,
        )
        val validatedDraft = when (val validation = EntryRules.validate(
            title = draft.title,
            body = draft.body,
            diaryDate = draft.diaryDate,
            minute = draft.minute,
            zoneId = draft.zoneId,
        )) {
            is EntryValidationResult.Invalid -> {
                _state.update { it.copy(error = validation.error.toEditorError()) }
                return
            }
            is EntryValidationResult.Valid -> validation.draft
        }
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val result = if (snapshot.entryId == null) {
                repository.createEntry(validatedDraft)
            } else {
                val revision = snapshot.expectedRevision
                if (revision == null) {
                    SaveEntryResult.NotFound
                } else {
                    repository.updateEntry(snapshot.entryId, revision, validatedDraft)
                }
            }
            when (result) {
                is SaveEntryResult.Success -> {
                    val dateText = DiaryDates.formatDate(validatedDraft.diaryDate)
                    val timeText = DiaryDates.formatMinute(validatedDraft.minute)
                    _state.update {
                        it.copy(
                            saving = false,
                            entryId = result.entryId,
                            expectedRevision = result.revision,
                            title = validatedDraft.title,
                            body = validatedDraft.body,
                            dateText = dateText,
                            timeText = timeText,
                            zoneId = validatedDraft.zoneId,
                            initialTitle = validatedDraft.title,
                            initialBody = validatedDraft.body,
                            initialDateText = dateText,
                            initialTimeText = timeText,
                            initialZoneId = validatedDraft.zoneId,
                            error = null,
                            savedEntryId = result.entryId,
                        )
                    }
                }
                is SaveEntryResult.Invalid -> {
                    _state.update {
                        it.copy(saving = false, error = result.error.toEditorError())
                    }
                }
                SaveEntryResult.StaleRevision -> {
                    _state.update {
                        it.copy(saving = false, error = EditorError.STALE_REVISION)
                    }
                }
                SaveEntryResult.NotFound -> {
                    _state.update { it.copy(saving = false, error = EditorError.MISSING) }
                }
                is SaveEntryResult.Failure -> {
                    _state.update { it.copy(saving = false, error = EditorError.SAVE_FAILED) }
                }
            }
        }
    }

    private fun EntryValidationError.toEditorError(): EditorError = when (this) {
        EntryValidationError.Empty -> EditorError.EMPTY
        is EntryValidationError.TooLong -> when (field) {
            EntryField.TITLE -> EditorError.TITLE_TOO_LONG
            else -> EditorError.BODY_TOO_LONG
        }
        is EntryValidationError.InvalidCharacters -> when (field) {
            EntryField.TITLE -> EditorError.TITLE_INVALID
            EntryField.BODY -> EditorError.BODY_INVALID
            EntryField.CONTENT -> EditorError.CONTENT_INVALID
        }
    }

    companion object {
        fun factory(
            repository: DiaryRepository,
            clockProvider: ClockProvider,
            entryId: String?,
            initialDate: String?,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                EditorViewModel(
                    repository = repository,
                    clockProvider = clockProvider,
                    entryId = entryId,
                    initialDate = initialDate,
                )
            }
        }
    }
}
