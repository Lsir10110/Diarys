package dev.localdiary.app.feature.editor

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.core.today
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.DiaryDates
import dev.localdiary.app.domain.DraftRules
import dev.localdiary.app.domain.EntryRules
import dev.localdiary.app.domain.model.Draft
import dev.localdiary.app.domain.model.DraftCommitResult
import dev.localdiary.app.domain.model.DraftDiscardResult
import dev.localdiary.app.domain.model.DraftSaveResult
import dev.localdiary.app.domain.model.DraftSnapshot
import dev.localdiary.app.domain.model.EntryField
import dev.localdiary.app.domain.model.EntryValidationError
import dev.localdiary.app.domain.model.OpenDraftResult
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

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

data class EditorConflict(
    val savedAtMs: Long,
    val currentUpdatedMs: Long?,
)

data class EditorUiState(
    val loading: Boolean = true,
    val missing: Boolean = false,
    val draftId: String? = null,
    val draftOf: String? = null,
    val baseRevision: Long? = null,
    val expectedRevision: Long = 0,
    val diaryDate: LocalDate? = null,
    val minute: Int = 0,
    val zoneId: String = "",
    val dateText: String = "",
    val timeText: String = "",
    val mood: String? = null,
    val place: String? = null,
    val tags: List<String> = emptyList(),
    val images: List<String> = emptyList(),
    val restored: Boolean = false,
    val dirty: Boolean = false,
    val pending: Boolean = false,
    val saving: Boolean = false,
    val savedAtMs: Long? = null,
    val titleLength: Int = 0,
    val bodyLength: Int = 0,
    val error: EditorError? = null,
    val completing: Boolean = false,
    val savedEntryId: String? = null,
    val exitPrompt: Boolean = false,
    val exitNow: Boolean = false,
    val conflict: EditorConflict? = null,
    val staleBase: Boolean = false,
    val currentUpdatedMs: Long? = null,
    val viewOriginalId: String? = null,
)

class EditorViewModel(
    private val repository: DiaryRepository,
    private val clockProvider: ClockProvider,
    private val entryId: String?,
    private val draftId: String?,
    private val initialDate: String?,
) : ViewModel() {
    private val _state = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    val titleState = TextFieldState()
    val bodyState = TextFieldState()

    val titleInputTransformation = InputTransformation {
        val candidate = asCharSequence().toString()
        if (candidate.length > EntryRules.MAX_TITLE_LENGTH) {
            _state.update { it.copy(error = EditorError.TITLE_TOO_LONG) }
            revertAllChanges()
        } else if (candidate.any { it == '\n' || it == '\r' || it == '\t' || it == '\u0000' } ||
            EntryRules.hasUnpairedSurrogate(candidate)
        ) {
            _state.update { it.copy(error = EditorError.TITLE_INVALID) }
            revertAllChanges()
        }
    }

    val bodyInputTransformation = InputTransformation {
        val candidate = asCharSequence().toString()
        val normalized = EntryRules.normalizeLineEndings(candidate)
        if (normalized.length > EntryRules.MAX_BODY_LENGTH) {
            _state.update { it.copy(error = EditorError.BODY_TOO_LONG) }
            revertAllChanges()
        } else if (normalized.contains('\u0000') ||
            EntryRules.hasUnpairedSurrogate(normalized)
        ) {
            _state.update { it.copy(error = EditorError.BODY_INVALID) }
            revertAllChanges()
        } else if (normalized != candidate) {
            replace(0, length, normalized)
        }
    }

    private var initialTitle = ""
    private var initialBody = ""
    private var initialDateText = ""
    private var initialTimeText = ""
    private var initialZoneId = ""

    private var savedSnapshot: DraftSnapshot? = null
    private var changeSeq = 0L
    private var ackedSeq = 0L
    private var lastChangeAtNanos = 0L
    private var firstPendingAtNanos: Long? = null
    private var observersStarted = false
    private var sessionClosed = false
    private val saveSignals = Channel<Unit>(Channel.CONFLATED)
    private val writeMutex = Mutex()

    init {
        viewModelScope.launch { initialize() }
    }

    private suspend fun initialize() {
        _state.update { it.copy(loading = true, missing = false, error = null) }
        try {
            val result = if (draftId != null) {
                repository.openDraftById(draftId)
            } else {
                val date = initialDate?.let(DiaryDates::parseDate) ?: clockProvider.today()
                repository.openDraft(entryId, date)
            }
            when (result) {
                is OpenDraftResult.Ready -> applyDraft(result)
                OpenDraftResult.NotFound -> _state.update {
                    it.copy(
                        loading = false,
                        missing = true,
                        error = EditorError.MISSING,
                    )
                }
                is OpenDraftResult.Failure -> _state.update {
                    it.copy(loading = false, error = EditorError.LOAD_FAILED)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _state.update { it.copy(loading = false, error = EditorError.LOAD_FAILED) }
        }
    }

    private fun applyDraft(result: OpenDraftResult.Ready) {
        val draft = result.draft
        titleState.setTextAndPlaceCursorAtEnd(draft.title)
        bodyState.setTextAndPlaceCursorAtEnd(draft.body)
        initialTitle = draft.title
        initialBody = draft.body
        initialDateText = DiaryDates.formatDate(draft.diaryDate)
        initialTimeText = DiaryDates.formatMinute(draft.minute)
        initialZoneId = draft.zoneId
        savedSnapshot = draft.toSnapshot()
        changeSeq = 0
        ackedSeq = 0
        firstPendingAtNanos = null
        _state.value = EditorUiState(
            loading = false,
            missing = false,
            draftId = draft.id,
            draftOf = draft.draftOf,
            baseRevision = draft.baseRevision,
            expectedRevision = draft.revision,
            diaryDate = draft.diaryDate,
            minute = draft.minute,
            zoneId = draft.zoneId,
            dateText = initialDateText,
            timeText = initialTimeText,
            mood = draft.mood,
            place = draft.place,
            tags = draft.tags,
            images = draft.images,
            restored = result.restored,
            dirty = false,
            savedAtMs = draft.updatedMs.takeIf { draft.revision > 0 },
            titleLength = DraftRules.codePointCount(draft.title),
            bodyLength = DraftRules.codePointCount(draft.body),
            staleBase = result.staleBase,
            currentUpdatedMs = result.currentUpdatedMs,
        )
        if (!observersStarted) {
            observersStarted = true
            viewModelScope.launch { observeChanges() }
            viewModelScope.launch { saveLoop() }
        }
    }

    fun retryLoad() {
        if (!observersStarted) {
            viewModelScope.launch { initialize() }
        }
    }

    private data class ObservedText(
        val title: String,
        val body: String,
        val dateText: String,
        val timeText: String,
        val zoneId: String,
        val titleComposing: Boolean,
        val bodyComposing: Boolean,
    )

    private data class ContentKey(
        val title: String,
        val body: String,
        val dateText: String,
        val timeText: String,
        val zoneId: String,
    )

    private data class TextSnapshot(
        val title: String,
        val body: String,
        val titleComposing: Boolean,
        val bodyComposing: Boolean,
    )

    private fun observed(): ObservedText {
        val st = _state.value
        return ObservedText(
            title = titleState.text.toString(),
            body = bodyState.text.toString(),
            dateText = st.dateText,
            timeText = st.timeText,
            zoneId = st.zoneId,
            titleComposing = titleState.composition != null,
            bodyComposing = bodyState.composition != null,
        )
    }

    private suspend fun observeChanges() {
        val textFlow = snapshotFlow {
            TextSnapshot(
                title = titleState.text.toString(),
                body = bodyState.text.toString(),
                titleComposing = titleState.composition != null,
                bodyComposing = bodyState.composition != null,
            )
        }
        val metadataFlow = _state
            .map { Triple(it.dateText, it.timeText, it.zoneId) }
            .distinctUntilChanged()
        var lastContent: ContentKey? = null
        var wasComposing = false
        combine(textFlow, metadataFlow) { text, metadata ->
            ObservedText(
                title = text.title,
                body = text.body,
                dateText = metadata.first,
                timeText = metadata.second,
                zoneId = metadata.third,
                titleComposing = text.titleComposing,
                bodyComposing = text.bodyComposing,
            )
        }.collect { observed ->
            val content = ContentKey(
                observed.title,
                observed.body,
                observed.dateText,
                observed.timeText,
                observed.zoneId,
            )
            val changed = lastContent != null && content != lastContent
            val composing = observed.titleComposing || observed.bodyComposing
            val st = _state.value
            lastContent = content
            if (changed) {
                if (st.completing || st.savedEntryId != null || sessionClosed) {
                    wasComposing = composing
                    return@collect
                }
                changeSeq += 1
                val now = System.nanoTime()
                lastChangeAtNanos = now
                if (firstPendingAtNanos == null) firstPendingAtNanos = now
                val dirty = computeDirty(observed)
                _state.update {
                    it.copy(
                        dirty = dirty,
                        pending = true,
                        titleLength = DraftRules.codePointCount(observed.title),
                        bodyLength = DraftRules.codePointCount(observed.body),
                        error = null,
                    )
                }
            } else {
                _state.update {
                    it.copy(
                        titleLength = DraftRules.codePointCount(observed.title),
                        bodyLength = DraftRules.codePointCount(observed.body),
                    )
                }
            }
            val compositionChanged = wasComposing != composing
            wasComposing = composing
            if ((changed || compositionChanged) && !composing && !sessionClosed) {
                val current = _state.value
                if (!current.completing && current.savedEntryId == null) {
                    saveSignals.trySend(Unit)
                }
            }
        }
    }

    private fun computeDirty(observed: ObservedText): Boolean =
        observed.title != initialTitle ||
            observed.body != initialBody ||
            observed.dateText != initialDateText ||
            observed.timeText != initialTimeText ||
            observed.zoneId != initialZoneId

    private sealed interface SnapshotParse {
        data class Ok(val snapshot: DraftSnapshot) : SnapshotParse
        data class Invalid(val error: EditorError) : SnapshotParse
    }

    private fun parseSnapshot(observed: ObservedText): SnapshotParse {
        val date = DiaryDates.parseDate(observed.dateText)
            ?: return SnapshotParse.Invalid(EditorError.INVALID_DATE)
        val minute = DiaryDates.parseMinute(observed.timeText)
            ?: return SnapshotParse.Invalid(EditorError.INVALID_TIME)
        val st = _state.value
        return SnapshotParse.Ok(
            DraftSnapshot(
                title = observed.title,
                body = EntryRules.normalizeLineEndings(observed.body),
                diaryDate = date,
                minute = minute,
                zoneId = observed.zoneId,
                draftOf = st.draftOf,
                baseRevision = st.baseRevision,
                mood = st.mood,
                place = st.place,
                tags = st.tags,
                images = st.images,
            ),
        )
    }

    private suspend fun saveLoop() {
        for (signal in saveSignals) {
            while (true) {
                val st = _state.value
                if (st.loading || st.missing || st.completing || st.exitPrompt ||
                    st.exitNow || st.savedEntryId != null || sessionClosed || st.draftId == null
                ) {
                    break
                }
                if (changeSeq <= ackedSeq) break
                val currentObserved = observed()
                if (currentObserved.titleComposing || currentObserved.bodyComposing) break
                val nowNanos = System.nanoTime()
                val first = firstPendingAtNanos ?: lastChangeAtNanos
                val deadline = minOf(
                    lastChangeAtNanos + DEBOUNCE_NANOS,
                    first + MAX_INTERVAL_NANOS,
                )
                val waitNanos = deadline - nowNanos
                if (waitNanos > 0) {
                    delay((waitNanos + 999_999L) / 1_000_000L)
                    continue
                }
                val parsed = parseSnapshot(currentObserved)
                if (parsed is SnapshotParse.Invalid) {
                    _state.update { it.copy(error = parsed.error) }
                    break
                }
                val snapshot = (parsed as SnapshotParse.Ok).snapshot
                val seqAtStart = changeSeq
                val result = writeMutex.withLock {
                    if (sessionClosed || _state.value.completing || _state.value.exitNow ||
                        _state.value.savedEntryId != null
                    ) {
                        return@withLock null
                    }
                    _state.update { it.copy(saving = true) }
                    try {
                        repository.flushDraft(
                            draftId = st.draftId,
                            expectedRevision = _state.value.expectedRevision,
                            snapshot = snapshot,
                        )
                    } finally {
                        _state.update { it.copy(saving = false) }
                    }
                }
                if (result == null) break
                when (result) {
                    is DraftSaveResult.Success -> {
                        savedSnapshot = snapshot
                        ackedSeq = maxOf(ackedSeq, seqAtStart)
                        if (ackedSeq >= changeSeq) firstPendingAtNanos = null
                        _state.update {
                            it.copy(
                                expectedRevision = result.revision,
                                savedAtMs = result.updatedMs,
                                staleBase = result.staleBase,
                                currentUpdatedMs = result.currentUpdatedMs,
                                pending = ackedSeq < changeSeq,
                            )
                        }
                    }
                    is DraftSaveResult.Invalid -> {
                        _state.update { it.copy(error = result.error.toEditorError()) }
                        break
                    }
                    DraftSaveResult.NotFound -> {
                        _state.update { it.copy(error = EditorError.SAVE_FAILED) }
                        break
                    }
                    DraftSaveResult.StaleRevision -> {
                        _state.update { it.copy(error = EditorError.STALE_REVISION) }
                        break
                    }
                    is DraftSaveResult.Failure -> {
                        _state.update { it.copy(error = EditorError.SAVE_FAILED) }
                        break
                    }
                }
            }
        }
    }

    private suspend fun performFlushLocked(
        draftId: String,
        snapshot: DraftSnapshot,
        seqAtStart: Long,
    ): Boolean {
        val result = try {
            repository.flushDraft(
                draftId = draftId,
                expectedRevision = _state.value.expectedRevision,
                snapshot = snapshot,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            DraftSaveResult.Failure(IllegalStateException("flush failed"))
        }
        return when (result) {
            is DraftSaveResult.Success -> {
                savedSnapshot = snapshot
                ackedSeq = maxOf(ackedSeq, seqAtStart)
                if (ackedSeq >= changeSeq) firstPendingAtNanos = null
                _state.update {
                    it.copy(
                        expectedRevision = result.revision,
                        savedAtMs = result.updatedMs,
                        staleBase = result.staleBase,
                        currentUpdatedMs = result.currentUpdatedMs,
                        pending = ackedSeq < changeSeq,
                    )
                }
                true
            }
            is DraftSaveResult.Invalid -> {
                _state.update { it.copy(error = result.error.toEditorError()) }
                false
            }
            DraftSaveResult.NotFound -> {
                _state.update { it.copy(error = EditorError.SAVE_FAILED) }
                false
            }
            DraftSaveResult.StaleRevision -> {
                _state.update { it.copy(error = EditorError.STALE_REVISION) }
                false
            }
            is DraftSaveResult.Failure -> {
                _state.update { it.copy(error = EditorError.SAVE_FAILED) }
                false
            }
        }
    }

    private suspend fun settleComposition() {
        withTimeoutOrNull(1200) {
            snapshotFlow {
                titleState.composition != null || bodyState.composition != null
            }.first { !it }
        }
    }

    fun complete() {
        val st = _state.value
        if (st.loading || st.missing || st.completing || st.savedEntryId != null ||
            sessionClosed || st.draftId == null
        ) {
            return
        }
        val current = observed()
        val dirty = computeDirty(current)
        if (!st.restored && !dirty) {
            if (st.draftOf == null && current.title.isBlank() && current.body.isBlank()) {
                _state.update { it.copy(error = EditorError.EMPTY) }
                return
            }
            _state.update { it.copy(completing = true, error = null, exitPrompt = false) }
            viewModelScope.launch {
                sessionClosed = true
                writeMutex.withLock {
                    repository.discardDraft(st.draftId, _state.value.expectedRevision)
                }
                _state.update { it.copy(completing = false, exitNow = true) }
            }
            return
        }
        _state.update { it.copy(completing = true, error = null, exitPrompt = false, conflict = null) }
        viewModelScope.launch { completeInternal(st.draftId) }
    }

    private suspend fun completeInternal(draftId: String) {
        settleComposition()
        writeMutex.withLock {
            if (sessionClosed) return@withLock
            val currentObserved = observed()
            val parsed = parseSnapshot(currentObserved)
            if (parsed is SnapshotParse.Invalid) {
                _state.update { it.copy(error = parsed.error, completing = false) }
                sessionClosed = false
                return@withLock
            }
            val snapshot = (parsed as SnapshotParse.Ok).snapshot
            val seqAtStart = changeSeq
            if (snapshot != savedSnapshot || seqAtStart > ackedSeq ||
                _state.value.expectedRevision <= 0
            ) {
                _state.update { it.copy(saving = true) }
                val flushed = try {
                    performFlushLocked(draftId, snapshot, seqAtStart)
                } finally {
                    _state.update { it.copy(saving = false) }
                }
                if (!flushed) {
                    _state.update { it.copy(completing = false) }
                    return@withLock
                }
            }
            when (val result = repository.commitDraft(draftId, _state.value.expectedRevision)) {
                is DraftCommitResult.Success -> {
                    sessionClosed = true
                    _state.update {
                        it.copy(
                            completing = false,
                            saving = false,
                            savedEntryId = result.entryId,
                            dirty = false,
                            exitPrompt = false,
                            conflict = null,
                            error = null,
                        )
                    }
                }
                is DraftCommitResult.Conflict -> {
                    _state.update {
                        it.copy(
                            completing = false,
                            conflict = EditorConflict(result.savedAtMs, result.currentUpdatedMs),
                            staleBase = true,
                            currentUpdatedMs = result.currentUpdatedMs,
                            error = null,
                        )
                    }
                }
                is DraftCommitResult.Invalid -> {
                    _state.update {
                        it.copy(completing = false, error = result.error.toEditorError())
                    }
                }
                DraftCommitResult.StaleRevision -> {
                    _state.update {
                        it.copy(completing = false, error = EditorError.STALE_REVISION)
                    }
                }
                DraftCommitResult.NotFound -> {
                    _state.update {
                        it.copy(completing = false, error = EditorError.MISSING)
                    }
                }
                is DraftCommitResult.Failure -> {
                    _state.update {
                        it.copy(completing = false, error = EditorError.SAVE_FAILED)
                    }
                }
            }
        }
    }

    fun onDateChange(value: String) {
        val st = _state.value
        if (st.loading || st.missing || st.completing || st.savedEntryId != null) return
        _state.update {
            it.copy(
                dateText = value,
                zoneId = clockProvider.zone().id,
                error = null,
            )
        }
    }

    fun onTimeChange(value: String) {
        val st = _state.value
        if (st.loading || st.missing || st.completing || st.savedEntryId != null) return
        _state.update { it.copy(timeText = value, error = null) }
    }

    fun requestExit() {
        val st = _state.value
        if (st.loading || st.missing || st.completing || st.savedEntryId != null ||
            sessionClosed
        ) {
            return
        }
        val current = observed()
        if (!computeDirty(current)) {
            if (st.draftId != null && !st.restored) {
                _state.update { it.copy(completing = true, error = null) }
                viewModelScope.launch {
                    sessionClosed = true
                    writeMutex.withLock {
                        repository.discardDraft(st.draftId, _state.value.expectedRevision)
                    }
                    _state.update { it.copy(completing = false, exitNow = true) }
                }
            } else {
                sessionClosed = true
                _state.update { it.copy(exitNow = true) }
            }
            return
        }
        _state.update { it.copy(exitPrompt = true, error = null) }
    }

    fun dismissExitPrompt() {
        _state.update { it.copy(exitPrompt = false) }
    }

    fun keepDraftAndExit() {
        val st = _state.value
        if (st.completing || st.draftId == null || st.savedEntryId != null) return
        _state.update { it.copy(exitPrompt = false, completing = true, error = null) }
        viewModelScope.launch {
            settleComposition()
            val ok = writeMutex.withLock {
                val parsed = parseSnapshot(observed())
                if (parsed is SnapshotParse.Invalid) {
                    _state.update { it.copy(error = parsed.error) }
                    return@withLock false
                }
                val snapshot = (parsed as SnapshotParse.Ok).snapshot
                val seq = changeSeq
                if (snapshot == savedSnapshot && seq <= ackedSeq) {
                    true
                } else {
                    _state.update { it.copy(saving = true) }
                    try {
                        performFlushLocked(st.draftId, snapshot, seq)
                    } finally {
                        _state.update { it.copy(saving = false) }
                    }
                }
            }
            if (ok) {
                sessionClosed = true
                _state.update { it.copy(completing = false, exitNow = true) }
            } else {
                _state.update { it.copy(completing = false) }
            }
        }
    }

    fun discardAndExit() {
        val st = _state.value
        if (st.completing || st.draftId == null) return
        _state.update { it.copy(exitPrompt = false, completing = true, error = null) }
        viewModelScope.launch {
            val ok = writeMutex.withLock {
                val draftId = _state.value.draftId ?: return@withLock true
                when (repository.discardDraft(draftId, _state.value.expectedRevision)) {
                    DraftDiscardResult.Success -> true
                    DraftDiscardResult.StaleRevision -> {
                        _state.update { it.copy(error = EditorError.STALE_REVISION) }
                        false
                    }
                    is DraftDiscardResult.Failure -> {
                        _state.update { it.copy(error = EditorError.SAVE_FAILED) }
                        false
                    }
                }
            }
            if (ok) {
                sessionClosed = true
                _state.update { it.copy(completing = false, exitNow = true) }
            } else {
                _state.update { it.copy(completing = false) }
            }
        }
    }

    fun dismissConflict() {
        _state.update { it.copy(conflict = null) }
    }

    fun saveAsNewFromConflict() {
        val st = _state.value
        if (st.completing || st.draftId == null) return
        _state.update { it.copy(conflict = null, completing = true, error = null) }
        viewModelScope.launch {
            settleComposition()
            val ok = writeMutex.withLock {
                val parsed = parseSnapshot(observed())
                if (parsed is SnapshotParse.Invalid) {
                    _state.update { it.copy(error = parsed.error) }
                    return@withLock false
                }
                val snapshot = (parsed as SnapshotParse.Ok).snapshot
                val seq = changeSeq
                if (snapshot != savedSnapshot || seq > ackedSeq) {
                    _state.update { it.copy(saving = true) }
                    val flushed = try {
                        performFlushLocked(st.draftId, snapshot, seq)
                    } finally {
                        _state.update { it.copy(saving = false) }
                    }
                    if (!flushed) return@withLock false
                }
                when (val result = repository.saveDraftAsNew(
                    st.draftId,
                    _state.value.expectedRevision,
                )) {
                    is DraftCommitResult.Success -> {
                        sessionClosed = true
                        _state.update {
                            it.copy(
                                savedEntryId = result.entryId,
                                dirty = false,
                                completing = false,
                                conflict = null,
                                error = null,
                            )
                        }
                        true
                    }
                    is DraftCommitResult.Invalid -> {
                        _state.update {
                            it.copy(error = result.error.toEditorError(), completing = false)
                        }
                        false
                    }
                    DraftCommitResult.StaleRevision -> {
                        _state.update {
                            it.copy(error = EditorError.STALE_REVISION, completing = false)
                        }
                        false
                    }
                    DraftCommitResult.NotFound -> {
                        _state.update {
                            it.copy(error = EditorError.MISSING, completing = false)
                        }
                        false
                    }
                    is DraftCommitResult.Conflict -> {
                        _state.update {
                            it.copy(error = EditorError.SAVE_FAILED, completing = false)
                        }
                        false
                    }
                    is DraftCommitResult.Failure -> {
                        _state.update {
                            it.copy(error = EditorError.SAVE_FAILED, completing = false)
                        }
                        false
                    }
                }
            }
            if (!ok) _state.update { it.copy(completing = false) }
        }
    }

    fun viewOriginalFromConflict() {
        val st = _state.value
        if (st.draftOf != null) {
            _state.update { it.copy(conflict = null, viewOriginalId = st.draftOf) }
        }
    }

    fun consumeViewOriginal() {
        _state.update { it.copy(viewOriginalId = null) }
    }

    fun consumeExitNow() {
        _state.update { it.copy(exitNow = false) }
    }

    fun onStop() {
        val st = _state.value
        if (sessionClosed || st.completing || st.loading || st.missing ||
            st.savedEntryId != null || st.draftId == null
        ) {
            return
        }
        if (observed().let { it.titleComposing || it.bodyComposing }) return
        if (changeSeq <= ackedSeq) return
        val seq = changeSeq
        viewModelScope.launch {
            writeMutex.withLock {
                val now = _state.value
                if (sessionClosed || now.completing || now.exitNow ||
                    now.savedEntryId != null
                ) {
                    return@withLock
                }
                val latest = observed()
                if (latest.titleComposing || latest.bodyComposing) return@withLock
                val parsed = parseSnapshot(latest) as? SnapshotParse.Ok ?: return@withLock
                if (parsed.snapshot == savedSnapshot && seq <= ackedSeq) return@withLock
                _state.update { it.copy(saving = true) }
                try {
                    performFlushLocked(st.draftId, parsed.snapshot, seq)
                } finally {
                    _state.update { it.copy(saving = false) }
                }
            }
        }
        saveSignals.trySend(Unit)
    }

    private fun Draft.toSnapshot(): DraftSnapshot = DraftSnapshot(
        title = title,
        body = body,
        diaryDate = diaryDate,
        minute = minute,
        zoneId = zoneId,
        draftOf = draftOf,
        baseRevision = baseRevision,
        mood = mood,
        place = place,
        tags = tags,
        images = images,
    )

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
        private const val DEBOUNCE_NANOS = 600_000_000L
        private const val MAX_INTERVAL_NANOS = 3_000_000_000L

        fun factory(
            repository: DiaryRepository,
            clockProvider: ClockProvider,
            entryId: String?,
            draftId: String?,
            initialDate: String?,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                EditorViewModel(
                    repository = repository,
                    clockProvider = clockProvider,
                    entryId = entryId,
                    draftId = draftId,
                    initialDate = initialDate,
                )
            }
        }
    }
}
