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
        val writes = mutableListOf<String>()
        var commits = 0
        var latency = 0L
        var fail = false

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
            writes.add(snapshot.body)
            return DraftSaveResult.Success(expectedRevision + 1, 100)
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
        override suspend fun getEntry(id: String) = error("unexpected")
        override suspend fun createEntry(draft: EntryDraftInput) = error("unexpected")
        override suspend fun updateEntry(id: String, expectedRevision: Long, draft: EntryDraftInput) = error("unexpected")
        override suspend fun discardDraft(draftId: String, expectedRevision: Long) = error("unexpected")
        override suspend fun saveDraftAsNew(draftId: String, expectedRevision: Long) = error("unexpected")
    }
}
