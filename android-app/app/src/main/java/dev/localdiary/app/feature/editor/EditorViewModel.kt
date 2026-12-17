package dev.localdiary.app.feature.editor

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
import dev.localdiary.app.domain.MetadataRules
import dev.localdiary.app.domain.model.Draft
import dev.localdiary.app.domain.model.ImageAttachResult
import dev.localdiary.app.domain.model.ImageIssue
import dev.localdiary.app.domain.model.ImageSource
import dev.localdiary.app.domain.model.ImageInsertion
import dev.localdiary.app.domain.model.ImagePlacement
import dev.localdiary.app.domain.model.withImage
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
    MISSING_IMAGE,
    TITLE_TOO_LONG,
    TITLE_INVALID,
    BODY_TOO_LONG,
    BODY_INVALID,
    CONTENT_INVALID,
    INVALID_DATE,
    INVALID_TIME,
    MISSING,
    LOAD_FAILED,
    COMPOSING,
    BUSY,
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
    val imageBusy: Boolean = false,
    val pickerRequested: Boolean = false,
    val imageIssue: ImageIssue? = null,
    val waitingImages: Int = 0,
    val processingIndex: Int = 0,
    val processingCount: Int = 0,
    val restored: Boolean = false,
    val resumePrompt: Boolean = false,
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
    private val handle: SavedStateHandle? = null,
    private val sessions: EditorSessions? = null,
    private val nanoTime: () -> Long = System::nanoTime,
) : ViewModel() {
    private val _state = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    val titleState = TextFieldState()
    val blocks = EditorBlocks()
    val bodyState get() = blocks.fields.first()
    private var initialPlacements = emptyList<ImagePlacement>()
    private var pendingInsert: LongArray? = handle?.get("photoTarget")
        set(value) {
            field = value
            handle?.set("photoTarget", value)
        }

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
        if (normalized.length + blocks.length - originalText.length > EntryRules.MAX_BODY_LENGTH) {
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

    private data class Metadata(val mood: String?, val place: String?, val tags: List<String>)
    private fun EditorUiState.metadata() = Metadata(mood, place, tags)
    private lateinit var initialMetadata: Metadata
    private var initialImages = emptyList<String>()
    private var pendingSelection = emptyList<ImageSource>()
    private var failedSelection = emptyList<ImageSource>()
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
    private var lease: String? = null
    private var stoppingWrite: kotlinx.coroutines.Job? = null

    override fun onCleared() {
        val key = lease ?: return
        val job = stoppingWrite
        if (job == null) sessions?.release(key) else job.invokeOnCompletion { sessions?.release(key) }
    }

    init {
        viewModelScope.launch { initialize() }
    }

    private suspend fun initialize() {
        _state.update { it.copy(loading = true, missing = false, error = null) }
        try {
            val resumeId = handle?.get<String>("activeDraft")
            val targetId = draftId ?: resumeId
            val found = targetId?.let { repository.openDraftById(it) }
            val result = if (found == null || (found == OpenDraftResult.NotFound && draftId == null)) {
                val date = initialDate?.let(DiaryDates::parseDate) ?: clockProvider.today()
                repository.openDraft(entryId, date)
            } else found
            when (result) {
                is OpenDraftResult.Ready -> {
                    // A pristine editor has an ID but no row when Android kills it inside the picker.
                    val ready = if (resumeId != null && draftId == null && found == OpenDraftResult.NotFound &&
                        result.draft.revision == 0L
                    ) result.copy(draft = result.draft.copy(id = resumeId)) else result
                    val key = ready.draft.draftOf ?: ready.draft.id
                    if (sessions != null && lease != key && !sessions.acquire(key)) {
                        _state.update { it.copy(loading = false, error = EditorError.BUSY) }
                        return
                    }
                    lease = key
                    sessions?.register(
                        key = key,
                        flush = { flushForMaintenance() },
                        resume = { saveSignals.trySend(Unit) },
                    )
                    applyDraft(ready, entryId != null && ready.restored && ready.draft.id != resumeId)
                }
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

    private fun applyDraft(result: OpenDraftResult.Ready, askResume: Boolean) {
        val draft = result.draft
        titleState.setTextAndPlaceCursorAtEnd(draft.title)
        blocks.restore(draft.body, draft.images, draft.placements)
        initialPlacements = blocks.placements()
        if (!askResume) handle?.set("activeDraft", draft.id)
        initialMetadata = Metadata(draft.mood, draft.place, draft.tags)
        initialImages = draft.images
        initialTitle = draft.title
        initialBody = draft.body
        initialDateText = DiaryDates.formatDate(draft.diaryDate)
        initialTimeText = DiaryDates.formatMinute(draft.minute)
        initialZoneId = draft.zoneId
        savedSnapshot = draft.toSnapshot().copy(placements = initialPlacements)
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
            resumePrompt = askResume,
            dirty = false,
            savedAtMs = draft.updatedMs.takeIf { draft.revision > 0 },
            titleLength = DraftRules.codePointCount(draft.title),
            bodyLength = DraftRules.codePointCount(draft.body),
            staleBase = result.staleBase,
            currentUpdatedMs = result.currentUpdatedMs,
        )
        if (!askResume) startEditing()
    }

    private fun startEditing() {
        startObservers()
        if (pendingSelection.isNotEmpty()) {
            val selection = pendingSelection
            pendingSelection = emptyList()
            addImages(selection)
        }
    }

    private fun startObservers() {
        if (!observersStarted) {
            observersStarted = true
            viewModelScope.launch { observeChanges() }
            viewModelScope.launch { saveLoop() }
        }
    }

    fun continueExisting() {
        if (!_state.value.resumePrompt || _state.value.completing) return
        handle?.set("activeDraft", _state.value.draftId)
        _state.update { it.copy(resumePrompt = false, error = null) }
        startEditing()
    }

    fun discardExisting() {
        val st = _state.value
        if (!st.resumePrompt || st.completing || st.draftId == null) return
        _state.update { it.copy(completing = true) }
        viewModelScope.launch {
            if (discardCurrent(st.draftId)) {
                _state.value = EditorUiState()
                initialize()
            }
        }
    }

    fun retrySave() {
        if (_state.value.error != EditorError.SAVE_FAILED) return
        _state.update { it.copy(error = null) }
        if (changeSeq > ackedSeq) saveSignals.trySend(Unit)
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
        val metadata: Metadata,
        val titleComposing: Boolean,
        val bodyComposing: Boolean,
    )

    private data class ContentKey(val title: String, val body: String, val fields: Fields)

    private data class Fields(val date: String, val time: String, val zone: String, val metadata: Metadata)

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
            body = blocks.body(),
            dateText = st.dateText,
            timeText = st.timeText,
            zoneId = st.zoneId,
            metadata = st.metadata(),
            titleComposing = titleState.composition != null,
            bodyComposing = blocks.composing,
        )
    }

    private suspend fun observeChanges() {
        val textFlow = snapshotFlow {
            TextSnapshot(
                title = titleState.text.toString(),
                body = blocks.body(),
                titleComposing = titleState.composition != null,
                bodyComposing = blocks.composing,
            )
        }
        val metadataFlow = _state
            .map { Fields(it.dateText, it.timeText, it.zoneId, it.metadata()) }
            .distinctUntilChanged()
        var lastContent = ContentKey(initialTitle, initialBody,
            Fields(initialDateText, initialTimeText, initialZoneId, initialMetadata))
        var wasComposing = false
        combine(textFlow, metadataFlow) { text, fields -> text to fields }.collect { (text, fields) ->
            val observed = ObservedText(
                title = text.title,
                body = text.body,
                dateText = fields.date,
                timeText = fields.time,
                zoneId = fields.zone,
                metadata = fields.metadata,
                titleComposing = text.titleComposing,
                bodyComposing = text.bodyComposing,
            )
            val content = ContentKey(text.title, text.body, fields)
            val changed = content != lastContent
            val composing = observed.titleComposing || observed.bodyComposing
            val st = _state.value
            lastContent = content
            if (changed) {
                if (st.completing || st.savedEntryId != null || sessionClosed) {
                    wasComposing = composing
                    return@collect
                }
                changeSeq += 1
                val now = nanoTime()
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
            observed.zoneId != initialZoneId ||
            observed.metadata != initialMetadata ||
            _state.value.images != initialImages || blocks.placements() != initialPlacements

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
                mood = observed.metadata.mood,
                place = observed.metadata.place,
                tags = observed.metadata.tags,
                images = st.images,
                placements = blocks.placements(),
            ),
        )
    }

    private suspend fun saveLoop() {
        for (signal in saveSignals) {
            while (true) {
                val st = _state.value
                if (sessions?.maintenance?.value == true) break
                if (st.loading || st.missing || st.completing || st.imageBusy || st.exitPrompt ||
                    st.exitNow || st.savedEntryId != null || sessionClosed || st.draftId == null
                ) {
                    break
                }
                if (changeSeq <= ackedSeq) break
                val currentObserved = observed()
                if (currentObserved.titleComposing || currentObserved.bodyComposing) break
                val nowNanos = nanoTime()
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
                val ok = writeMutex.withLock {
                    val latest = _state.value
                    if (sessionClosed || latest.completing || latest.imageBusy || latest.exitNow || latest.exitPrompt ||
                        latest.savedEntryId != null || seqAtStart <= ackedSeq
                    ) return@withLock false
                    if (seqAtStart != changeSeq) return@withLock true
                    _state.update { it.copy(saving = true) }
                    try {
                        performFlushLocked(st.draftId, snapshot, seqAtStart)
                    } finally {
                        _state.update { it.copy(saving = false) }
                    }
                }
                if (!ok) break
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
        return acknowledge(result, snapshot, seqAtStart)
    }

    private fun acknowledge(result: DraftSaveResult, snapshot: DraftSnapshot, seqAtStart: Long): Boolean {
        return when (result) {
            is DraftSaveResult.Success -> {
                savedSnapshot = snapshot
                ackedSeq = maxOf(ackedSeq, seqAtStart)
                if (ackedSeq >= changeSeq) firstPendingAtNanos = null
                _state.update {
                    it.copy(
                        images = snapshot.images,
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

    private suspend fun settleComposition(): Boolean {
        val settled = withTimeoutOrNull(1200) {
            snapshotFlow {
                titleState.composition != null || blocks.composing
            }.first { !it }
        }
        if (settled == null) {
            _state.update { it.copy(completing = false, error = EditorError.COMPOSING) }
            saveSignals.trySend(Unit)
            return false
        }
        return true
    }

    // Image changes use the same revision queue as text. Publish a new order only after commit.
    private fun imageAction(action: suspend (String, DraftSnapshot) -> Unit) {
        val st = _state.value
        if (sessionClosed || st.draftId == null || st.imageBusy || st.completing || st.resumePrompt ||
            st.exitPrompt || st.exitNow || st.savedEntryId != null || st.waitingImages > 0
        ) return
        _state.update { it.copy(imageBusy = true, imageIssue = null, error = null) }
        viewModelScope.launch {
            try {
                if (!settleComposition()) return@launch
                writeMutex.withLock {
                    val parsed = parseSnapshot(observed()) as? SnapshotParse.Ok ?: return@withLock
                    if (!sessionClosed) action(st.draftId, parsed.snapshot)
                }
            } finally {
                _state.update {
                    it.copy(imageBusy = false, processingIndex = 0, processingCount = 0,
                        dirty = computeDirty(observed()))
                }
                if (changeSeq > ackedSeq) saveSignals.trySend(Unit)
            }
        }
    }

    fun requestPicker() = imageAction { id, snapshot ->
        if (snapshot.images.size >= DraftRules.MAX_IMAGES) return@imageAction
        if (snapshot != savedSnapshot && !performFlushLocked(id, snapshot, changeSeq)) return@imageAction
        val target = blocks.target()
        pendingInsert = longArrayOf(target.index.toLong(), target.offset16.toLong(),
            _state.value.expectedRevision, snapshot.baseRevision ?: -1)
        _state.update { it.copy(pickerRequested = true) }
    }

    fun pickerLaunched() { _state.update { it.copy(pickerRequested = false) } }
    fun pickerFailed() { pendingInsert = null; _state.update { it.copy(pickerRequested = false, imageIssue = ImageIssue.PICKER_FAILED) } }

    fun addImages(selection: List<ImageSource>) {
        if (selection.isEmpty()) {
            pendingInsert = null
            return
        }
        if (_state.value.loading || _state.value.resumePrompt) {
            pendingSelection = selection
            return
        }
        imageAction { id, snapshot ->
            val saved = pendingInsert
            var target = if (saved != null) ImageInsertion(saved[0].toInt(), saved[1].toInt()) else blocks.target()
            if (!blocks.accepts(target) || (saved != null &&
                (saved[2] != _state.value.expectedRevision || saved[3] != (snapshot.baseRevision ?: -1L)))) {
                pickerFailed()
                return@imageAction
            }
            var current = snapshot
            val room = DraftRules.MAX_IMAGES - current.images.size
            val batch = selection.take(room)
            var notice = if (selection.size > room) ImageIssue.LIMIT else null
            for ((index, source) in batch.withIndex()) {
                _state.update { it.copy(processingIndex = index + 1, processingCount = batch.size) }
                val result = repository.attachImage(id, _state.value.expectedRevision, current, target, source)
                when (result) {
                    is ImageAttachResult.Added -> {
                        current = current.withImage(result.hash, target)
                        blocks.insert(target, result.hash)
                        target = target.copy(index = target.index + 1)
                        pendingInsert = longArrayOf(target.index.toLong(), target.offset16.toLong(),
                            result.save.revision, current.baseRevision ?: -1)
                        acknowledge(result.save, current, ++changeSeq)
                    }
                    is ImageAttachResult.Rejected -> {
                        if (result.issue == ImageIssue.DUPLICATE) {
                            if (notice == null) notice = result.issue
                            continue
                        }
                        pauseImport(batch.drop(index), result.issue)
                        return@imageAction
                    }
                    is ImageAttachResult.SaveFailed -> {
                        acknowledge(result.save, current, changeSeq)
                        pauseImport(batch.drop(index), ImageIssue.WRITE_FAILED)
                        return@imageAction
                    }
                }
            }
            pendingInsert = null
            _state.update { it.copy(imageIssue = notice) }
        }
    }

    private fun pauseImport(remaining: List<ImageSource>, issue: ImageIssue) {
        failedSelection = remaining
        _state.update { it.copy(imageIssue = issue, waitingImages = remaining.size) }
    }

    fun resolveImageIssue(retry: Boolean) {
        if (_state.value.imageBusy) return
        val selection = if (retry) failedSelection else failedSelection.drop(1)
        failedSelection = emptyList()
        _state.update { it.copy(imageIssue = null, waitingImages = 0, error = null) }
        addImages(selection)
    }

    fun moveImage(from: Int, to: Int) = imageAction { id, snapshot ->
        if (from !in snapshot.images.indices || to !in snapshot.images.indices || from == to) return@imageAction
        val images = snapshot.images.toMutableList().apply { add(to, removeAt(from)) }
        val captions = snapshot.placements.map { it.caption }.toMutableList().apply { add(to, removeAt(from)) }
        changeImages(id, snapshot.copy(images = images,
            placements = snapshot.placements.mapIndexed { i, slot -> slot.copy(caption = captions[i]) }))
    }

    fun changeCaption(index: Int, caption: String) = imageAction { id, snapshot ->
        if (index !in snapshot.images.indices || snapshot.placements[index].caption == caption) return@imageAction
        val slots = snapshot.placements.toMutableList()
        slots[index] = slots[index].copy(caption = caption)
        changeImages(id, snapshot.copy(placements = slots))
    }

    fun removeImage(index: Int) = imageAction { id, snapshot ->
        if (index !in snapshot.images.indices) return@imageAction
        changeImages(id, snapshot.copy(
            images = snapshot.images.filterIndexed { i, _ -> i != index },
            placements = snapshot.placements.filterIndexed { i, _ -> i != index },
        ), removed = index)
    }

    private suspend fun changeImages(id: String, next: DraftSnapshot, removed: Int? = null) {
        val seq = ++changeSeq
        if (performFlushLocked(id, next, seq)) {
            blocks.applySaved(next.images, next.placements, removed)
        } else {
            // No optimistic state to undo. Keep any pending text changes eligible for autosave.
            if (changeSeq == seq) changeSeq--
            _state.update { it.copy(imageIssue = ImageIssue.WRITE_FAILED) }
        }
    }

    fun complete() {
        val st = _state.value
        if (st.imageBusy || st.waitingImages > 0 || st.loading || st.missing || st.completing || st.savedEntryId != null ||
            sessionClosed || st.draftId == null
        ) {
            return
        }
        val current = observed()
        val dirty = computeDirty(current)
        if (!st.restored && !dirty && !current.titleComposing && !current.bodyComposing) {
            if (st.draftOf == null && st.images.isEmpty() && current.title.isBlank() && current.body.isBlank()) {
                _state.update { it.copy(error = EditorError.EMPTY) }
                return
            }
            discardAndExit()
            return
        }
        _state.update { it.copy(completing = true, error = null, exitPrompt = false, conflict = null) }
        viewModelScope.launch { completeInternal(st.draftId) }
    }

    private suspend fun completeInternal(draftId: String) {
        if (!settleComposition()) return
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

    // The date/time dialogs own partial input. Only a confirmed value enters the save queue.
    fun onMetadataChange(mood: String?, place: String?, tags: List<String>) {
        val st = _state.value
        if (st.loading || st.completing || st.imageBusy || st.waitingImages > 0 || st.resumePrompt ||
            st.savedEntryId != null || sessionClosed) return
        val cleaned = MetadataRules.place(place)
        val sorted = MetadataRules.sortedTags(tags)
        if (!MetadataRules.valid(mood, cleaned, sorted)) return
        _state.update { it.copy(mood = mood, place = cleaned, tags = sorted, error = null) }
    }

    fun onDateChange(value: String) {
        val date = DiaryDates.parseDate(value) ?: return
        val st = _state.value
        if (st.loading || st.missing || st.completing || st.savedEntryId != null) return
        _state.update {
            it.copy(
                dateText = DiaryDates.formatDate(date),
                diaryDate = date,
                zoneId = clockProvider.zone().id,
                error = null,
            )
        }
    }

    fun onTimeChange(value: String) {
        val st = _state.value
        if (st.loading || st.missing || st.completing || st.savedEntryId != null) return
        val minute = DiaryDates.parseMinute(value) ?: return
        _state.update { it.copy(timeText = DiaryDates.formatMinute(minute), minute = minute, error = null) }
    }

    fun requestExit() {
        val st = _state.value
        if (st.imageBusy || st.waitingImages > 0 || st.loading || st.missing || st.completing || st.savedEntryId != null ||
            sessionClosed
        ) {
            return
        }
        val current = observed()
        if (!computeDirty(current) && !current.titleComposing && !current.bodyComposing) {
            // Reverting a restored draft may still need to undo an already persisted edit.
            // Queue behind any in-flight write before comparing with the acknowledged snapshot.
            if (st.restored) keepDraftAndExit() else discardAndExit()
            return
        }
        _state.update { it.copy(exitPrompt = true, error = null) }
    }

    fun dismissExitPrompt() {
        _state.update { it.copy(exitPrompt = false) }
        if (changeSeq > ackedSeq) saveSignals.trySend(Unit)
    }

    fun keepDraftAndExit() {
        val st = _state.value
        if (st.completing || st.draftId == null || st.savedEntryId != null) return
        _state.update { it.copy(exitPrompt = false, completing = true, error = null) }
        viewModelScope.launch {
            if (!settleComposition()) return@launch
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

    private suspend fun discardCurrent(id: String): Boolean = writeMutex.withLock {
        val revision = _state.value.expectedRevision
        if (revision == 0L) return@withLock true
        when (repository.discardDraft(id, revision)) {
            DraftDiscardResult.Success -> true
            DraftDiscardResult.StaleRevision -> {
                _state.update { it.copy(completing = false, error = EditorError.STALE_REVISION) }
                false
            }
            is DraftDiscardResult.Failure -> {
                _state.update { it.copy(completing = false, error = EditorError.SAVE_FAILED) }
                false
            }
        }
    }

    fun discardAndExit() {
        val st = _state.value
        if (st.completing || st.draftId == null || sessionClosed) return
        _state.update { it.copy(exitPrompt = false, completing = true, error = null) }
        viewModelScope.launch {
            if (discardCurrent(st.draftId)) {
                sessionClosed = true
                _state.update { it.copy(completing = false, exitNow = true) }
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
            if (!settleComposition()) return@launch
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

    /** Starts/ends only through EditorSessions maintenance; never waits for composition to settle. */
    internal suspend fun flushForMaintenance(): Boolean {
        val initial = _state.value
        if (initial.loading || initial.completing || initial.imageBusy || initial.waitingImages > 0 ||
            initial.resumePrompt || initial.exitPrompt || initial.pickerRequested
        ) return false
        if (initial.missing || initial.savedEntryId != null || sessionClosed || initial.draftId == null) return true
        if (titleState.composition != null || blocks.composing) return false
        return writeMutex.withLock {
            repeat(3) {
                val st = _state.value
                if (sessionClosed || st.savedEntryId != null) return@withLock true
                if (st.loading || st.completing || st.imageBusy || st.waitingImages > 0 ||
                    st.resumePrompt || st.exitPrompt || st.pickerRequested
                ) return@withLock false
                if (st.missing || st.draftId == null) return@withLock st.missing
                val observed = observed()
                if (observed.titleComposing || observed.bodyComposing) return@withLock false
                val parsed = parseSnapshot(observed)
                if (parsed is SnapshotParse.Invalid) return@withLock false
                val snapshot = (parsed as SnapshotParse.Ok).snapshot
                val seq = changeSeq
                if (snapshot == savedSnapshot && seq <= ackedSeq) return@withLock true
                _state.update { it.copy(saving = true) }
                val ok = try {
                    performFlushLocked(st.draftId, snapshot, seq)
                } finally {
                    _state.update { it.copy(saving = false) }
                }
                if (!ok) return@withLock false
                if (snapshot == savedSnapshot && changeSeq <= ackedSeq) return@withLock true
            }
            false
        }
    }

    fun onStop() {
        val st = _state.value
        if (sessionClosed || st.imageBusy || st.completing || st.loading || st.missing ||
            st.savedEntryId != null || st.draftId == null
        ) {
            return
        }
        if (observed().let { it.titleComposing || it.bodyComposing }) return
        val snapshot = (parseSnapshot(observed()) as? SnapshotParse.Ok)?.snapshot ?: return
        if (changeSeq <= ackedSeq && snapshot == savedSnapshot && !st.saving) return
        val seq = changeSeq
        stoppingWrite = (sessions?.scope ?: viewModelScope).launch {
            writeMutex.withLock {
                val now = _state.value
                if (sessionClosed || now.imageBusy || now.completing || now.exitNow ||
                    now.savedEntryId != null
                ) {
                    return@withLock
                }
                if (seq < changeSeq || (snapshot == savedSnapshot && seq <= ackedSeq)) return@withLock
                _state.update { it.copy(saving = true) }
                try {
                    performFlushLocked(st.draftId, snapshot, seq)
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
        EntryValidationError.MissingImage -> EditorError.MISSING_IMAGE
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
            sessions: EditorSessions? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                EditorViewModel(
                    repository = repository,
                    clockProvider = clockProvider,
                    entryId = entryId,
                    draftId = draftId,
                    initialDate = initialDate,
                    handle = createSavedStateHandle(),
                    sessions = sessions,
                )
            }
        }
    }
}

/** One writer per entry (or independent draft) across navigation stacks and windows. */
class EditorSessions {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val active = mutableSetOf<String>()
    private val _maintenance = MutableStateFlow(false)
    val maintenance: StateFlow<Boolean> = _maintenance.asStateFlow()
    private val participants = mutableMapOf<String, Participant>()
    private val maintenanceMutex = Mutex()
    private var maintenanceActive = false

    private class Participant(
        val flush: suspend () -> Boolean,
        val resume: () -> Unit,
    )

    @Synchronized fun acquire(key: String): Boolean {
        if (maintenanceActive) return false
        return active.add(key)
    }

    @Synchronized fun hasActive(): Boolean = active.isNotEmpty()

    @Synchronized fun release(key: String) {
        active.remove(key)
        participants.remove(key)
    }

    @Synchronized fun register(key: String, flush: suspend () -> Boolean, resume: () -> Unit) {
        participants[key] = Participant(flush, resume)
    }

    suspend fun beginMaintenance(): Boolean = maintenanceMutex.withLock {
        synchronized(this) {
            if (maintenanceActive) return@withLock false
            maintenanceActive = true
            _maintenance.value = true
        }
        true
    }

    suspend fun flushAll(): Boolean {
        val snapshot = synchronized(this) { participants.values.toList() }
        for (participant in snapshot) {
            val ok = try {
                participant.flush()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (!ok) return false
        }
        return true
    }

    suspend fun endMaintenance() = maintenanceMutex.withLock {
        val snapshot = synchronized(this) {
            maintenanceActive = false
            _maintenance.value = false
            participants.values.toList()
        }
        snapshot.forEach { it.resume() }
    }
}
