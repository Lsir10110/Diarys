package dev.localdiary.app.feature.settings

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.data.db.testEntry
import dev.localdiary.app.data.files.AssetStore
import dev.localdiary.app.data.reader.MemoryReaderPreferences
import dev.localdiary.app.data.reader.ReaderFontScale
import dev.localdiary.app.data.reader.ReaderTurnSpeed
import dev.localdiary.app.data.repo.RoomDiaryRepository
import dev.localdiary.app.feature.editor.EditorSessions
import dev.localdiary.app.feature.testBackupManager
import dev.localdiary.app.feature.testTxtManager
import dev.localdiary.app.navigation.DiaryNavHost
import dev.localdiary.app.ui.components.LocalAssetStore
import dev.localdiary.app.ui.theme.DiaryTheme
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class SettingsUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: DiaryDb
    private lateinit var repository: RoomDiaryRepository
    private lateinit var clock: ClockProvider
    private lateinit var sessions: EditorSessions
    private lateinit var prefs: MemoryReaderPreferences
    private val tempRoots = mutableListOf<File>()

    @Before
    fun start() {
        clock = object : ClockProvider {
            override fun now() = Instant.parse("2026-12-17T02:00:00Z")
            override fun zone() = ZoneId.of("Asia/Shanghai")
        }
        db = Room.inMemoryDatabaseBuilder(context, DiaryDb::class.java).build()
        repository = RoomDiaryRepository(db, clock, idGenerator = { "settings-0" })
        sessions = EditorSessions()
        prefs = MemoryReaderPreferences()
        runBlocking {
            db.documentDao().insert(testEntry("settings-entry"))
        }
    }

    @After
    fun finish() {
        db.close()
        tempRoots.forEach { it.deleteRecursively() }
    }

    private fun launchUi() {
        val root = File(context.cacheDir, "settings-test-${UUID.randomUUID()}").apply { mkdirs() }
        tempRoots += root
        val store = AssetStore(root, root)
        ui.setContent {
            CompositionLocalProvider(LocalAssetStore provides store) {
                DiaryTheme {
                    DiaryNavHost(
                        repository = repository,
                        clockProvider = clock,
                        sessions = sessions,
                        backupManager = testBackupManager(context, db, clock, sessions),
                        txtManager = testTxtManager(context, clock, repository),
                        readerPreferences = prefs,
                        assetStore = store,
                    )
                }
            }
        }
    }

    private fun waitFor(matcher: androidx.compose.ui.test.SemanticsMatcher) {
        ui.waitUntil(10000) { ui.onAllNodes(matcher).fetchSemanticsNodes().size == 1 }
    }

    private fun waitGone(tag: String) {
        ui.waitUntil(10000) { ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty() }
    }

    private fun openSettings() {
        ui.onNodeWithText("我的").performClick()
        waitFor(hasText("阅读设置"))
        ui.onNodeWithText("阅读设置").performClick()
        waitFor(hasTestTag("reader_settings"))
    }

    private fun goBackFromSettings() {
        ui.onNodeWithContentDescription("返回").performClick()
        waitGone("reader_settings")
        waitFor(hasText("阅读设置"))
    }

    @Test
    fun readerSettingsDefaultsPersistAndMeetTouchTargets() {
        launchUi()
        openSettings()

        ui.onNodeWithTag("reader_settings_font_normal").assertIsSelected()
        ui.onNodeWithTag("reader_settings_speed_normal").assertIsSelected()
        ui.onNodeWithTag("reader_settings_reduce_motion").assertIsOff()

        for (tag in listOf(
            "reader_settings_font_small",
            "reader_settings_font_normal",
            "reader_settings_font_large",
            "reader_settings_speed_slow",
            "reader_settings_speed_normal",
            "reader_settings_speed_fast",
            "reader_settings_reduce_motion",
        )) {
            ui.onNodeWithTag(tag).assertHeightIsAtLeast(48.dp)
        }

        ui.onNodeWithTag("reader_settings_font_large").performClick()
        ui.waitUntil(10000) {
            runBlocking { prefs.fontScale.first() } == ReaderFontScale.LARGE
        }
        ui.onNodeWithTag("reader_settings_speed_fast").performClick()
        ui.waitUntil(10000) {
            runBlocking { prefs.turnSpeed.first() } == ReaderTurnSpeed.FAST
        }
        ui.onNodeWithTag("reader_settings_reduce_motion").performClick()
        ui.waitUntil(10000) { runBlocking { prefs.reduceMotion.first() } }

        ui.onNodeWithTag("reader_settings_font_large").assertIsSelected()
        ui.onNodeWithTag("reader_settings_speed_fast").assertIsSelected()
        ui.onNodeWithTag("reader_settings_reduce_motion").assertIsOn()

        goBackFromSettings()
        ui.onNodeWithText("阅读设置").performClick()
        waitFor(hasTestTag("reader_settings"))

        ui.onNodeWithTag("reader_settings_font_large").assertIsSelected()
        ui.onNodeWithTag("reader_settings_speed_fast").assertIsSelected()
        ui.onNodeWithTag("reader_settings_reduce_motion").assertIsOn()

        ui.onNodeWithTag("reader_settings_speed_slow").performClick()
        ui.waitUntil(10000) {
            runBlocking { prefs.turnSpeed.first() } == ReaderTurnSpeed.SLOW
        }
        ui.onNodeWithTag("reader_settings_reduce_motion").performClick()
        ui.waitUntil(10000) { !runBlocking { prefs.reduceMotion.first() } }
        assertEquals(ReaderFontScale.LARGE, runBlocking { prefs.fontScale.first() })
        assertTrue(runBlocking { prefs.turnSpeed.first() } == ReaderTurnSpeed.SLOW)
        assertFalse(runBlocking { prefs.reduceMotion.first() })
    }

    @Test
    fun resetNoticeIsShownAndCanBeDismissed() {
        prefs = MemoryReaderPreferences(initialResetNotice = true)
        launchUi()
        openSettings()

        waitFor(hasTestTag("reader_settings_reset_notice"))
        ui.onNodeWithTag("reader_settings_reset_notice")
            .assertExists()
        ui.onNodeWithText("偏好设置损坏，已恢复为默认值。").assertExists()
        assertTrue(runBlocking { prefs.preferencesReset.first() })

        ui.onNodeWithTag("reader_settings_reset_dismiss").performClick()
        waitGone("reader_settings_reset_notice")
        assertFalse(runBlocking { prefs.preferencesReset.first() })
    }

    @Test
    fun privacyPageExplainsDataRisksAndReturnsToMe() {
        launchUi()
        ui.onNodeWithText("我的").performClick()
        waitFor(hasText("隐私说明"))
        ui.onNodeWithText("隐私说明").performClick()
        waitFor(hasTestTag("privacy_screen"))

        ui.onNodeWithText("备份是未加密的明文").assertExists()
        ui.onNodeWithText("卸载会删除本机数据").assertExists()
        ui.onNodeWithText("完整备份是未加密的 ZIP", substring = true).assertExists()

        ui.onNodeWithContentDescription("返回").performClick()
        waitGone("privacy_screen")
        waitFor(hasText("阅读设置"))
    }
}
