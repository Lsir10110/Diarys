package dev.localdiary.app.feature.editor

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.performTextReplacement
import dev.localdiary.app.core.WriteGate
import dev.localdiary.app.data.files.AssetStore
import dev.localdiary.app.domain.model.DraftCommitResult
import dev.localdiary.app.domain.model.ImageAttachResult
import dev.localdiary.app.domain.model.ImageInsertion
import dev.localdiary.app.domain.model.ImagePlacement
import dev.localdiary.app.ui.components.LocalAssetStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.model.DraftSaveResult
import dev.localdiary.app.domain.model.DraftSnapshot
import kotlinx.coroutines.CompletableDeferred
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.repo.RoomDiaryRepository
import dev.localdiary.app.domain.model.EntryDraftInput
import dev.localdiary.app.domain.model.SaveEntryResult
import dev.localdiary.app.ui.theme.DiaryTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var database: DiaryDb
    private lateinit var repository: RoomDiaryRepository
    private val clock = MutableClock(
        instant = Instant.parse("2026-12-16T02:00:00Z"),
        zoneId = ZoneId.of("Asia/Shanghai"),
    )
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private var savedEntryId: String? = null
    private var savedCount = 0

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java).build()
        repository = RoomDiaryRepository(database, clock)
    }

    private fun openEditor(entryId: String? = null, hasDraft: Boolean = false) {
        compose.setContent {
            DiaryTheme {
                EditorRoute(
                    repository = repository,
                    clockProvider = clock,
                    entryId = entryId,
                    draftId = null,
                    initialDate = "2026-12-16",
                    onBack = {},
                    onSaved = {
                        savedEntryId = it
                        savedCount += 1
                    },
                )
            }
        }
        if (hasDraft) return
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("editor_title").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun discardFromResumePromptRestartsWithOriginalWithoutCreatingAnotherDraft() {
        val date = LocalDate.of(2026, 12, 16)
        val id = runBlocking {
            val entry = repository.createEntry(EntryDraftInput("原文", "山雨", date, 600, "UTC"))
                as SaveEntryResult.Success
            val opened = repository.openDraft(entry.entryId, date)
                as dev.localdiary.app.domain.model.OpenDraftResult.Ready
            repository.flushDraft(opened.draft.id, 0,
                dev.localdiary.app.domain.model.DraftSnapshot(
                    "待放弃", "春风", date, 600, "UTC", draftOf = entry.entryId, baseRevision = 1,
                ))
            entry.entryId
        }
        openEditor(id, hasDraft = true)
        compose.waitUntil(5_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasText("放弃草稿")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("放弃草稿").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("editor_title").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("原文").assertExists()
        compose.onNodeWithText("山雨").assertExists()
        assertEquals(0, runBlocking { repository.drafts().size })
        assertEquals(1L, runBlocking { repository.getEntry(id) }!!.revision)
    }

    @Test
    fun recreateActivityDuringCompletionWhileFirstAutoSaveIsBlocked() {
        val firstWrite = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val slow = object : DiaryRepository by repository {
            override suspend fun flushDraft(
                draftId: String, expectedRevision: Long, snapshot: DraftSnapshot,
            ): DraftSaveResult {
                if (firstWrite.complete(Unit)) release.await()
                return repository.flushDraft(draftId, expectedRevision, snapshot)
            }
        }
        fun attach() {
            compose.activityRule.scenario.onActivity { activity ->
                activity.setContent {
                    DiaryTheme {
                        EditorRoute(
                            repository = slow, clockProvider = clock, entryId = null, draftId = null,
                            initialDate = "2026-12-16", onBack = {},
                            onSaved = {
                                savedEntryId = it
                                savedCount++
                            },
                        )
                    }
                }
            }
        }
        try {
            attach()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("editor_body").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("editor_body").performTextInput("山")
            compose.waitUntil(5_000) { firstWrite.isCompleted }
            compose.onNodeWithTag("editor_body").performTextInput("雨")
            compose.onNodeWithText("完成").performClick()
            compose.activityRule.scenario.recreate()
            attach()
            compose.onNodeWithText("正在完成…").assertExists()
        } finally {
            release.complete(Unit)
        }
        compose.waitUntil(8_000) { savedEntryId != null }
        compose.waitForIdle()
        assertEquals(1, savedCount)
        assertEquals("山雨", runBlocking { repository.getEntry(savedEntryId!!) }!!.body)
        assertEquals(1, runBlocking { repository.timeline(null).size })
        assertEquals(0, runBlocking { repository.drafts().size })
    }

    @Test fun editBothSidesOfStoredPhotoAndSaveCaption() {
        val root = File(context.cacheDir, UUID.randomUUID().toString()).apply { mkdirs() }
        try {
            val store = AssetStore(root, root)
            repository = RoomDiaryRepository(database, clock, WriteGate(), store)
            val id = UUID.randomUUID().toString()
            val bytes = ByteArrayOutputStream()
            val bitmap = Bitmap.createBitmap(64, 40, Bitmap.Config.ARGB_8888)
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes))
            bitmap.recycle()
            val entry = runBlocking {
                val draft = DraftSnapshot("", "山海", LocalDate.of(2026, 12, 16), 500, "UTC")
                val added = repository.attachImage(id, 0, draft, ImageInsertion(0, 1)) {
                    bytes.toByteArray().inputStream()
                } as ImageAttachResult.Added
                (repository.commitDraft(id, added.save.revision) as DraftCommitResult.Success).entryId
            }
            compose.setContent {
                CompositionLocalProvider(LocalAssetStore provides store) {
                    DiaryTheme {
                        EditorRoute(repository, clock, entry, null, null, {}, { savedEntryId = it })
                    }
                }
            }
            compose.waitUntil(8000) {
                compose.onAllNodesWithTag("photo_loaded_0", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("山").assertExists()
            compose.onNodeWithText("海").assertExists()
            compose.onNodeWithTag("editor_body").performTextReplacement("雪山")
            compose.onNodeWithTag("editor_body_1").performTextReplacement("大海")
            compose.onNodeWithTag("photo_caption_0").performClick()
            compose.onNodeWithTag("caption_input").performTextInput("海岸")
            compose.onNodeWithTag("caption_save").performClick()
            compose.waitUntil(8000) { compose.onAllNodes(androidx.compose.ui.test.hasText("海岸")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("完成").performClick()
            compose.waitUntil(8000) { savedEntryId != null }
            val saved = runBlocking { repository.getEntry(entry) }!!
            assertEquals(entry, savedEntryId)
            assertEquals("雪山大海", saved.body)
            assertEquals(listOf(ImagePlacement(2, "海岸")), saved.placements)
        } finally {
            root.deleteRecursively()
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun autosavedDraftCompletesIntoExactlyOneEntryAndNotifiesOnce() {
        openEditor()
        compose.onNodeWithTag("editor_title").performClick()
        compose.onNodeWithTag("editor_title").performTextInput("自动化标题")
        compose.onNodeWithTag("editor_body").performClick()
        compose.onNodeWithTag("editor_body").performTextInput("自动化正文")

        compose.waitUntil(8_000) {
            runBlocking {
                repository.drafts().any { it.title == "自动化标题" && it.preview == "自动化正文" }
            }
        }
        assertEquals(1, runBlocking { repository.drafts().size })

        compose.onNodeWithText("完成").performClick()
        compose.waitUntil(8_000) { savedEntryId != null }
        compose.waitForIdle()

        val entryId = savedEntryId!!
        val entry = runBlocking { repository.getEntry(entryId) }
        assertNotNull(entry)
        assertEquals("自动化标题", entry!!.title)
        assertEquals("自动化正文", entry.body)
        assertEquals(1, runBlocking { repository.timeline(null).size })
        assertEquals(0, runBlocking { repository.drafts().size })
        assertEquals(1, savedCount)
    }

    @Test
    fun conflictOffersSaveAsNewAndLeavesOriginalUntouched() {
        val originalId = runBlocking {
            (repository.createEntry(
                EntryDraftInput(
                    title = "原文",
                    body = "原正文",
                    diaryDate = LocalDate.of(2026, 12, 16),
                    minute = 600,
                    zoneId = "Asia/Shanghai",
                ),
            ) as SaveEntryResult.Success).entryId
        }
        openEditor(entryId = originalId)
        compose.onNodeWithTag("editor_title").performClick()
        compose.onNodeWithTag("editor_title").performTextInput("新")
        compose.waitUntil(8_000) {
            runBlocking { repository.drafts().any { it.title == "原文新" } }
        }
        clock.instant = Instant.parse("2026-12-16T02:00:01Z")
        val external = runBlocking {
            repository.updateEntry(
                originalId,
                1L,
                EntryDraftInput(
                    title = "外部修改",
                    body = "外部正文",
                    diaryDate = LocalDate.of(2026, 12, 16),
                    minute = 600,
                    zoneId = "Asia/Shanghai",
                ),
            )
        }
        assertEquals(SaveEntryResult.Success(originalId, 2), external)

        compose.onNodeWithText("完成").performClick()
        compose.waitUntil(8_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasText("另存新篇"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("另存新篇").performClick()
        compose.waitUntil(8_000) { savedEntryId != null }

        val savedId = savedEntryId!!
        assertNotEquals(originalId, savedId)
        assertEquals("外部修改", runBlocking { repository.getEntry(originalId) }!!.title)
        assertEquals("外部正文", runBlocking { repository.getEntry(originalId) }!!.body)
        assertEquals("原文新", runBlocking { repository.getEntry(savedId) }!!.title)
        assertEquals(1, savedCount)
    }

    private class MutableClock(
        var instant: Instant,
        var zoneId: ZoneId,
    ) : ClockProvider {
        override fun now(): Instant = instant
        override fun zone(): ZoneId = zoneId
    }
}
