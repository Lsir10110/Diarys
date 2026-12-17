package dev.localdiary.app.feature

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.viewModelScope
import dev.localdiary.app.core.SystemClockProvider
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.model.*
import dev.localdiary.app.feature.editor.EditorViewModel
import dev.localdiary.app.feature.timeline.TimelineViewModel
import java.time.LocalDate
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EditorAndTimelineTest {
    private val dispatcher = StandardTestDispatcher()
    private val repo = RecordingRepository()

    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun teardown() { Dispatchers.resetMain() }

    private fun editor(block: TestScope.(EditorViewModel) -> Unit) = runTest(dispatcher) {
        val vm = EditorViewModel(repo, SystemClockProvider(), null, "draft", null,
            nanoTime = { testScheduler.currentTime * 1_000_000 })
        try {
            runCurrent()
            assertTrue(vm.state.value.restored)
            block(vm)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    private fun TestScope.edit(vm: EditorViewModel, body: String) {
        vm.bodyState.setTextAndPlaceCursorAtEnd(body)
        Snapshot.sendApplyNotifications()
        runCurrent()
    }

    @Test fun imageWritesSerializeWithTextAndNeverRollBackToAPreviousOrder() = editor { vm ->
        edit(vm, "配图")
        repo.latency = 900
        advanceTimeBy(650)
        val sources = listOf(1, 1, 2).map { ImageSource { byteArrayOf(it.toByte()).inputStream() } }
        vm.addImages(sources)
        vm.complete()
        advanceUntilIdle()
        assertEquals(0, repo.commits)
        assertEquals(ImageIssue.DUPLICATE, vm.state.value.imageIssue)
        val hashes = vm.state.value.images
        assertEquals(2, hashes.size)
        assertTrue(vm.state.value.dirty)
        vm.moveImage(1, 0)
        vm.onStop()
        advanceUntilIdle()
        assertEquals(hashes.reversed(), repo.snapshots.last().images)
        repo.fail = true
        vm.removeImage(0)
        advanceUntilIdle()
        assertEquals(hashes.reversed(), vm.state.value.images)
        repo.fail = false
        vm.removeImage(0)
        advanceUntilIdle()
        vm.complete()
        advanceUntilIdle()
        assertEquals(hashes.take(1), repo.snapshots.last().images)
        assertEquals(1, repo.commits)
    }

    @Test fun pickerFlushesTextFirstAndCancelDoesNotCreateAnotherWrite() = editor { vm ->
        edit(vm, "写到一半")
        repo.latency = 800
        vm.requestPicker()
        runCurrent()
        assertFalse(vm.state.value.pickerRequested)
        advanceUntilIdle()
        assertTrue(vm.state.value.pickerRequested)
        vm.pickerLaunched()
        vm.addImages(emptyList())
        vm.onStop()
        advanceUntilIdle()
        assertEquals(listOf("写到一半"), repo.writes)
        assertEquals(2L, vm.state.value.expectedRevision)
    }

    @Test fun inlinePhotosPreserveTextCaptionAndPositionThroughEdits() = editor { vm ->
        edit(vm, "早🌊晚")
        vm.bodyState.edit { selection = androidx.compose.ui.text.TextRange(3) }
        vm.requestPicker()
        advanceUntilIdle()
        vm.pickerLaunched()
        vm.addImages((1..2).map { ImageSource { byteArrayOf(it.toByte()).inputStream() } })
        advanceUntilIdle()
        assertEquals(listOf("早🌊", "", "晚"), vm.blocks.fields.map { it.text.toString() })
        assertEquals(listOf(3, 3), repo.snapshots.last().placements.map { it.offset16 })
        vm.blocks.fields[1].setTextAndPlaceCursorAtEnd("中午")
        Snapshot.sendApplyNotifications()
        advanceUntilIdle()
        assertEquals("早🌊中午晚", repo.snapshots.last().body)
        assertEquals(listOf(3, 5), repo.snapshots.last().placements.map { it.offset16 })
        vm.changeCaption(0, "海边")
        advanceUntilIdle()
        vm.moveImage(0, 1)
        advanceUntilIdle()
        assertEquals(ImagePlacement(5, "海边"), repo.snapshots.last().placements.last())
        vm.removeImage(0)
        advanceUntilIdle()
        assertEquals(listOf("早🌊中午", "晚"), vm.blocks.fields.map { it.text.toString() })
        assertEquals(listOf(ImagePlacement(5, "海边")), repo.snapshots.last().placements)
    }

    @Test fun failedSelectionBlocksCompletionAndSkipContinuesInOrder() = editor { vm ->
        val sources = (1..3).map { ImageSource { byteArrayOf(it.toByte()).inputStream() } }
        repo.reject = 2
        vm.addImages(sources)
        advanceUntilIdle()
        assertEquals(2, vm.state.value.waitingImages)
        vm.complete()
        advanceUntilIdle()
        assertEquals(0, repo.commits)
        vm.resolveImageIssue(false)
        advanceUntilIdle()
        assertEquals(listOf('1', '3'), vm.state.value.images.map { it.last() })
        assertEquals(0, vm.state.value.waitingImages)
    }

    @Test fun retryAndImageOnlyChangeAreProtectedOnExit() = editor { vm ->
        repo.reject = 1
        vm.addImages(listOf(ImageSource { byteArrayOf(1).inputStream() }))
        advanceUntilIdle()
        assertTrue(repo.writes.isEmpty())
        repo.reject = null
        vm.resolveImageIssue(true)
        advanceUntilIdle()
        assertTrue(vm.state.value.dirty)
        vm.requestExit()
        assertTrue(vm.state.value.exitPrompt)
        vm.keepDraftAndExit()
        advanceUntilIdle()
        assertTrue(vm.state.value.exitNow)
        assertEquals(1, repo.snapshots.single().images.size)
    }

    @Test fun cancelExitRestartsExpiredDebounce() = editor { vm ->
        edit(vm, "B")
        vm.requestExit()
        advanceTimeBy(850)
        assertTrue(repo.writes.isEmpty())
        vm.dismissExitPrompt()
        runCurrent()
        assertEquals(listOf("B"), repo.writes)
        assertFalse(vm.state.value.pending)
    }

    @Test fun revertAfterAutosaveFlushesBeforeExit() = editor { vm ->
        edit(vm, "B")
        advanceUntilIdle()
        edit(vm, "A")
        vm.requestExit()
        advanceUntilIdle()
        assertEquals(listOf("B", "A"), repo.writes)
        assertTrue(vm.state.value.exitNow)
    }

    @Test fun revertWhileWriteIsInFlightUsesNewRevision() = editor { vm ->
        repo.latency = 1500
        edit(vm, "B")
        advanceTimeBy(650)
        edit(vm, "A")
        vm.requestExit()
        assertFalse(vm.state.value.exitNow)
        advanceUntilIdle()
        assertEquals(listOf("B", "A"), repo.writes)
        assertTrue(vm.state.value.exitNow)
    }

    @Test fun failedRevertRemainsEditable() = editor { vm ->
        edit(vm, "B")
        advanceUntilIdle()
        repo.fail = true
        edit(vm, "A")
        vm.requestExit()
        advanceUntilIdle()
        assertFalse(vm.state.value.exitNow)
        assertNotNull(vm.state.value.error)
        repo.fail = false
        vm.retrySave()
        advanceUntilIdle()
        assertEquals(listOf("B", "A"), repo.writes)
    }

    @Test fun unfinishedMetadataCannotBlockBodyOrReplaceConfirmedDate() = editor { vm ->
        vm.onDateChange("2026-12-")
        vm.onTimeChange("23:")
        edit(vm, "B")
        advanceUntilIdle()
        assertEquals(listOf("B"), repo.writes)
        assertEquals(repo.date, vm.state.value.diaryDate)
        assertEquals(555, vm.state.value.minute)
    }

    @Test fun longInputIsPeriodicallyAcknowledged() = editor { vm ->
        repeat(30) {
            edit(vm, "文字$it")
            advanceTimeBy(500)
        }
        runCurrent()
        assertEquals(5, repo.writes.size)
        assertEquals("文字29", repo.writes.last())
    }

    @Test fun slowFirstWriteAndDoubleCompletionCommitOnlyLatestOnce() = editor { vm ->
        repo.latency = 1500
        edit(vm, "B")
        advanceTimeBy(700)
        edit(vm, "C")
        vm.complete()
        vm.complete()
        advanceUntilIdle()
        assertEquals(listOf("B", "C"), repo.writes)
        assertEquals(1, repo.commits)
        assertEquals("entry", vm.state.value.savedEntryId)
    }

    @Test fun metadataOnlyChangesAutoSaveAndClearingIsNotLostOnImmediateExit() = editor { vm ->
        vm.onMetadataChange("CALM", " 杭州 ", listOf("日常", "A", "A"))
        advanceUntilIdle()
        assertTrue(vm.state.value.dirty)
        assertEquals("杭州", repo.snapshots.single().place)
        assertEquals(listOf("A", "日常"), repo.snapshots.single().tags)
        vm.onMetadataChange(null, null, emptyList())
        vm.requestExit()
        advanceUntilIdle()
        assertTrue(vm.state.value.exitNow)
        assertEquals(null, repo.snapshots.last().place)
        assertEquals(null, repo.snapshots.last().mood)
        assertTrue(repo.snapshots.last().tags.isEmpty())
    }

    @Test fun queryDebouncesAndLateResultCannotReplaceNewerFilters() = runTest(dispatcher) {
        val vm = TimelineViewModel(repo, EntryQuery())
        try {
            vm.filter(EntryQuery("skipped"))
            advanceTimeBy(150)
            vm.filter(EntryQuery("slow"))
            advanceTimeBy(210)
            assertEquals(listOf("slow"), repo.queries)
            vm.filter(EntryQuery("new", favorite = true))
            advanceTimeBy(250)
            assertEquals("new", vm.state.value.items.single().id)
            advanceUntilIdle()
            assertEquals("new", vm.state.value.items.single().id)
            vm.filter(EntryQuery("a".repeat(101)))
            advanceUntilIdle()
            assertEquals(listOf("slow", "new"), repo.queries)
            assertTrue(vm.state.value.items.isEmpty())
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test fun refreshAndOldCursorCannotSkipMiddlePage() = runTest(dispatcher) {
        val vm = TimelineViewModel(repo)
        try {
            vm.refresh()
            advanceUntilIdle()
            vm.loadMore()
            advanceUntilIdle()
            assertEquals(60, vm.state.value.items.size)
            vm.refresh()
            vm.loadMore()
            advanceUntilIdle()
            assertEquals(60, vm.state.value.items.size)
            assertFalse(vm.state.value.endReached)
            repeat(2) {
                vm.loadMore()
                advanceUntilIdle()
            }
            assertEquals((1..65).map { it.toString() }, vm.state.value.items.map { it.id })
            assertTrue(vm.state.value.endReached)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    private class RecordingRepository : DiaryRepository {
        val date: LocalDate = LocalDate.of(2026, 12, 16)
        val snapshots = mutableListOf<DraftSnapshot>()
        val writes = mutableListOf<String>()
        var commits = 0
        var latency = 0L
        var fail = false
        var reject: Int? = null

        override suspend fun openDraftById(draftId: String) = OpenDraftResult.Ready(
            Draft(draftId, null, null, date, 555, "UTC", "", "A", null, null, 1, 1, 1),
            restored = true,
        )

        override suspend fun flushDraft(
            draftId: String, expectedRevision: Long, snapshot: DraftSnapshot,
        ): DraftSaveResult {
            delay(latency)
            assertEquals(1L + writes.size, expectedRevision)
            if (fail) return DraftSaveResult.Failure(IllegalStateException("disk full"))
            snapshots.add(snapshot)
            writes.add(snapshot.body)
            return DraftSaveResult.Success(expectedRevision + 1, 100)
        }

        override suspend fun attachImage(
            draftId: String, expectedRevision: Long, snapshot: DraftSnapshot,
            target: dev.localdiary.app.domain.model.ImageInsertion?, source: ImageSource,
        ): ImageAttachResult {
            val hash = source.open().use { it.read() }.toString().padStart(64, '0')
            if (hash.toInt() == reject) return ImageAttachResult.Rejected(ImageIssue.READ_FAILED)
            if (hash in snapshot.images) return ImageAttachResult.Rejected(ImageIssue.DUPLICATE)
            val result = flushDraft(draftId, expectedRevision, snapshot.withImage(hash, target))
            return if (result is DraftSaveResult.Success) ImageAttachResult.Added(hash, result)
            else ImageAttachResult.SaveFailed(result)
        }

        override suspend fun commitDraft(draftId: String, expectedRevision: Long): DraftCommitResult {
            assertEquals(1L + writes.size, expectedRevision)
            commits++
            return DraftCommitResult.Success("entry", 1)
        }

        override suspend fun timeline(cursor: TimelineCursor?): List<EntrySummary> {
            val start = cursor?.id?.toInt() ?: 0
            delay(if (start == 60) 50 else 10)
            return (start + 1..minOf(65, start + 30)).map {
                EntrySummary(it.toString(), date, 5, "", "", null, false, null)
            }
        }

        override suspend fun openDraft(entryId: String?, date: LocalDate) = error("unexpected")
        override suspend fun drafts() = error("unexpected")
        override suspend fun month(month: java.time.YearMonth) = error("unexpected")
        override suspend fun activeTags() = error("unexpected")
        override suspend fun places() = error("unexpected")
        override suspend fun setFavorite(id: String, revision: Long, value: Boolean) = error("unexpected")
        val queries = mutableListOf<String>()
        override suspend fun search(query: EntryQuery, skip: Int): List<EntrySummary> {
            queries.add(query.text)
            if (query.text == "slow") withContext(NonCancellable) { delay(1000) }
            return listOf(EntrySummary(query.text, date, 5, "", "", null, false, null))
        }
        override suspend fun trash(id: String, revision: Long) = error("unexpected")
        override suspend fun trashed(limit: Int) = error("unexpected")
        override suspend fun trashedEntry(id: String) = error("unexpected")
        override suspend fun restore(id: String, revision: Long) = error("unexpected")
        override suspend fun planPurge(sourceId: String?) = error("unexpected")
        override suspend fun purge(plan: PurgePlan) = error("unexpected")
        override suspend fun getEntry(id: String) = error("unexpected")
        override suspend fun createEntry(draft: EntryDraftInput) = error("unexpected")
        override suspend fun updateEntry(id: String, expectedRevision: Long, draft: EntryDraftInput) = error("unexpected")
        override suspend fun discardDraft(draftId: String, expectedRevision: Long) = error("unexpected")
        override suspend fun saveDraftAsNew(draftId: String, expectedRevision: Long) = error("unexpected")
        override suspend fun books() = error("unexpected")
        override suspend fun book(bookId: String) = error("unexpected")
        override suspend fun bookCandidate(entryId: String) = error("unexpected")
        override suspend fun bookCandidates(
            query: dev.localdiary.app.domain.model.BookPickQuery,
            after: dev.localdiary.app.domain.model.BookCursor?,
            limit: Int,
        ) = error("unexpected")
        override suspend fun createBook(spec: dev.localdiary.app.domain.model.BookSpec) = error("unexpected")
        override suspend fun renameBook(bookId: String, title: String) = error("unexpected")
        override suspend fun deleteBook(bookId: String) = error("unexpected")
        override suspend fun readingChapter(bookId: String, ordinal: Int) = error("unexpected")
        override suspend fun saveProgress(bookId: String, progress: BookProgress) = error("unexpected")
        override suspend fun saveBookmark(bookId: String, progress: BookProgress) = error("unexpected")
        override suspend fun clearBookmark(bookId: String) = error("unexpected")
    }
}
