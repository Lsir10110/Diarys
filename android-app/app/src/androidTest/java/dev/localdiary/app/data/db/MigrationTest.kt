package dev.localdiary.app.data.db

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val names = mutableListOf<String>()

    @get:Rule
    val helper = MigrationTestHelper(instrumentation, DiaryDb::class.java)

    @After
    fun cleanup() {
        names.forEach { context.deleteDatabase(it) }
    }

    private fun newName(): String =
        "migration-${UUID.randomUUID()}.db".also { names += it }

    @Test
    fun migrate2To3PreservesDataAndAddsImageColumns() {
        val name = newName()
        val entry = UUID.randomUUID().toString()
        val book = UUID.randomUUID().toString()
        val chapter = UUID.randomUUID().toString()
        val sha = "a".repeat(64)
        helper.createDatabase(name, 2).apply {
            execSQL("PRAGMA foreign_keys = ON")
            execSQL(
                "INSERT INTO document(id, kind, diary_date, minute, zone_id, title, body, favorite, created_ms, updated_ms, revision) " +
                    "VALUES(?, 'ENTRY', '2026-12-16', 600, 'Asia/Shanghai', '原文', '原正文', 1, 5, 5, 1)",
                arrayOf(entry),
            )
            execSQL(
                "INSERT INTO book(id, title, cover, created_ms) VALUES(?, '十二月', 'CLOTH', 5)",
                arrayOf(book),
            )
            execSQL(
                "INSERT INTO document(id, kind, diary_date, minute, zone_id, title, body, favorite, created_ms, updated_ms, revision, book_id, ordinal, source_id) " +
                    "VALUES(?, 'CHAPTER', '2026-12-16', 600, 'Asia/Shanghai', '江边散步', '章节正文', 0, 5, 5, 1, ?, 0, ?)",
                arrayOf(chapter, book, entry),
            )
            execSQL("INSERT INTO document_tag(document_id, tag) VALUES(?, '旅行')", arrayOf(chapter))
            execSQL(
                "INSERT INTO asset(sha256, mime, bytes, width, height) VALUES(?, 'image/jpeg', 10, 1, 1)",
                arrayOf(sha),
            )
            execSQL(
                "INSERT INTO document_image(document_id, position, sha256) VALUES(?, 0, ?)",
                arrayOf(chapter, sha),
            )
            execSQL(
                "INSERT INTO anchor(book_id, kind, ordinal, block, offset16, updated_ms) " +
                    "VALUES(?, 'PROGRESS', 0, 0, 5, 5)",
                arrayOf(book),
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(name, 3, true, MIGRATION_2_3)
        assertEquals(3, sqliteVersion(migrated))
        migrated.query("SELECT offset16, caption FROM document_image WHERE document_id = ?", arrayOf(chapter))
            .use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertTrue(cursor.isNull(0))
                assertEquals("", cursor.getString(1))
            }
        assertEquals("原正文", singleString(migrated, "SELECT body FROM document WHERE id = ?", entry))
        assertEquals("章节正文", singleString(migrated, "SELECT body FROM document WHERE id = ?", chapter))
        assertEquals(
            entry,
            singleString(migrated, "SELECT source_id FROM document WHERE id = ?", chapter),
        )
        assertEquals("旅行", singleString(migrated, "SELECT tag FROM document_tag WHERE document_id = ?", chapter))
        assertEquals(5L, singleLong(migrated, "SELECT offset16 FROM anchor WHERE book_id = ?", book))
        assertEquals(1L, singleLong(migrated, "SELECT count(*) FROM document_image WHERE document_id = ?", chapter))
        assertAuditClean(migrated)
        assertForeignKeysClean(migrated)
        assertEquals(listOf("ok"), integrityCheck(migrated))
        migrated.close()
    }

    @Test
    fun migrate1To3RekeysDraftsAndPreservesBookChapterLinks() {
        val name = newName()
        val entry = UUID.randomUUID().toString()
        val oldDraft = "draft-${UUID.randomUUID()}"
        val book = UUID.randomUUID().toString()
        val chapter = UUID.randomUUID().toString()
        val sha = "b".repeat(64)
        helper.createDatabase(name, 1).apply {
            execSQL("PRAGMA foreign_keys = ON")
            execSQL(
                "INSERT INTO document(id, kind, diary_date, minute, zone_id, title, body, favorite, created_ms, updated_ms, revision) " +
                    "VALUES(?, 'ENTRY', '2026-12-16', 600, 'Asia/Shanghai', '原文', '原正文', 0, 5, 5, 1)",
                arrayOf(entry),
            )
            execSQL(
                "INSERT INTO document(id, kind, diary_date, minute, zone_id, title, body, favorite, created_ms, updated_ms, revision, draft_of, base_revision) " +
                    "VALUES(?, 'DRAFT', '2026-12-16', 600, 'Asia/Shanghai', '', '修改', 0, 5, 5, 1, ?, 1)",
                arrayOf(oldDraft, entry),
            )
            execSQL("INSERT INTO book(id, title, cover, created_ms) VALUES(?, '十二月', 'CLOTH', 5)", arrayOf(book))
            execSQL(
                "INSERT INTO document(id, kind, diary_date, minute, zone_id, title, body, favorite, created_ms, updated_ms, revision, book_id, ordinal, source_id) " +
                    "VALUES(?, 'CHAPTER', '2026-12-16', 600, 'Asia/Shanghai', '江边散步', '章节正文', 0, 5, 5, 1, ?, 0, ?)",
                arrayOf(chapter, book, oldDraft),
            )
            execSQL("INSERT INTO document_tag(document_id, tag) VALUES(?, '旅行')", arrayOf(oldDraft))
            execSQL("INSERT INTO asset(sha256, mime, bytes, width, height) VALUES(?, 'image/jpeg', 10, 1, 1)", arrayOf(sha))
            execSQL("INSERT INTO document_image(document_id, position, sha256) VALUES(?, 0, ?)", arrayOf(oldDraft, sha))
            execSQL(
                "INSERT INTO anchor(book_id, kind, ordinal, block, offset16, updated_ms) " +
                    "VALUES(?, 'PROGRESS', 0, 0, 5, 5)",
                arrayOf(book),
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(name, 3, true, MIGRATION_1_2, MIGRATION_2_3)
        val rekeyed = singleString(migrated, "SELECT id FROM document WHERE kind = 'DRAFT'")
        assertFalse(rekeyed == oldDraft)
        assertEquals(4, UUID.fromString(rekeyed).version())
        assertEquals(entry, singleString(migrated, "SELECT draft_of FROM document WHERE id = ?", rekeyed))
        assertEquals(rekeyed, singleString(migrated, "SELECT source_id FROM document WHERE id = ?", chapter))
        assertEquals("旅行", singleString(migrated, "SELECT tag FROM document_tag WHERE document_id = ?", rekeyed))
        assertEquals(1L, singleLong(migrated, "SELECT count(*) FROM document_image WHERE document_id = ?", rekeyed))
        assertEquals(
            "",
            singleString(migrated, "SELECT caption FROM document_image WHERE document_id = ?", rekeyed),
        )
        val offsetIsNull = migrated
            .query("SELECT offset16 FROM document_image WHERE document_id = ?", arrayOf(rekeyed))
            .use { cursor -> cursor.moveToFirst() && cursor.isNull(0) }
        assertTrue(offsetIsNull)
        assertEquals(0, singleLong(migrated, "SELECT `block` FROM anchor WHERE book_id = ?", book).toInt())
        assertAuditClean(migrated)
        assertForeignKeysClean(migrated)
        migrated.close()
    }

    @Test
    fun failedMigrationRollsBackAndKeepsDatabaseForCompatibleRetry() {
        val name = newName()
        val entry = UUID.randomUUID().toString()
        val sha = "c".repeat(64)
        helper.createDatabase(name, 2).apply {
            execSQL("PRAGMA foreign_keys = ON")
            execSQL(
                "INSERT INTO document(id, kind, diary_date, minute, zone_id, title, body, favorite, created_ms, updated_ms, revision) " +
                    "VALUES(?, 'ENTRY', '2026-12-16', 600, 'Asia/Shanghai', '原文', '原正文', 0, 5, 5, 1)",
                arrayOf(entry),
            )
            execSQL("INSERT INTO asset(sha256, mime, bytes, width, height) VALUES(?, 'image/jpeg', 10, 1, 1)", arrayOf(sha))
            execSQL("INSERT INTO document_image(document_id, position, sha256) VALUES(?, 0, ?)", arrayOf(entry, sha))
            close()
        }

        val failing = Room.databaseBuilder(context, DiaryDb::class.java, name)
            .addMigrations(
                object : Migration(2, 3) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("ALTER TABLE document_image ADD COLUMN caption TEXT NOT NULL DEFAULT ''")
                        throw IllegalStateException("injected migration failure")
                    }
                },
            )
            .build()
        try {
            failing.openHelper.writableDatabase
            fail("expected injected migration failure")
        } catch (e: IllegalStateException) {
            assertEquals("injected migration failure", e.message)
        } finally {
            failing.close()
        }

        val raw = SQLiteDatabase.openDatabase(
            context.getDatabasePath(name).path,
            null,
            SQLiteDatabase.OPEN_READONLY,
        )
        try {
            assertEquals(2, raw.version)
            raw.rawQuery("SELECT body FROM document WHERE id = ?", arrayOf(entry)).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("原正文", cursor.getString(0))
            }
            raw.rawQuery("PRAGMA table_info(document_image)", null).use { cursor ->
                val columns = buildSet {
                    while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name")))
                }
                assertFalse("caption" in columns)
                assertFalse("offset16" in columns)
            }
        } finally {
            raw.close()
        }

        val retry = Room.databaseBuilder(context, DiaryDb::class.java, name)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .build()
        try {
            val sqlite = retry.openHelper.writableDatabase
            assertEquals(3, sqlite.version)
            val columns = retry.openHelper.readableDatabase
                .query("PRAGMA table_info(document_image)").use { cursor ->
                    buildSet {
                        while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name")))
                    }
                }
            assertTrue("caption" in columns)
            assertTrue("offset16" in columns)
            retry.openHelper.readableDatabase
                .query("SELECT body FROM document WHERE id = ?", arrayOf(entry)).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals("原正文", cursor.getString(0))
                }
        } finally {
            retry.close()
        }
    }

    private fun sqliteVersion(db: SupportSQLiteDatabase): Int =
        db.query("PRAGMA user_version").use { cursor ->
            if (!cursor.moveToFirst()) fail("no user_version")
            cursor.getInt(0)
        }

    private fun singleString(db: SupportSQLiteDatabase, sql: String, arg: String? = null): String =
        (if (arg == null) db.query(sql) else db.query(sql, arrayOf(arg))).use { cursor ->
            if (!cursor.moveToFirst()) fail("no row for $sql")
            cursor.getString(0)
        }

    private fun singleLong(db: SupportSQLiteDatabase, sql: String, arg: String): Long =
        db.query(sql, arrayOf(arg)).use { cursor ->
            if (!cursor.moveToFirst()) fail("no row for $sql")
            cursor.getLong(0)
        }

    private fun assertAuditClean(db: SupportSQLiteDatabase) {
        val auditSql = instrumentation.context.assets.open("audit.sql").bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
            .trim()
            .removeSuffix(";")
        val problems = db.query(auditSql).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add("${cursor.getString(0)}:${cursor.getString(1)}")
            }
        }
        assertEquals(emptyList<String>(), problems)
    }

    private fun assertForeignKeysClean(db: SupportSQLiteDatabase) {
        val problems = db.query("PRAGMA foreign_key_check").use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        "${cursor.getString(0)}:${cursor.getString(1)}->" +
                            "${cursor.getString(2)} row ${cursor.getString(3)}",
                    )
                }
            }
        }
        assertEquals(emptyList<String>(), problems)
    }

    private fun integrityCheck(db: SupportSQLiteDatabase): List<String> =
        db.query("PRAGMA integrity_check").use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.getString(0))
            }
        }
}
