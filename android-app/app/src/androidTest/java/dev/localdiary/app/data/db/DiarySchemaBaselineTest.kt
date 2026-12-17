package dev.localdiary.app.data.db

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DiarySchemaBaselineTest {
    private lateinit var context: Context
    private lateinit var roomDbName: String
    private lateinit var referenceDbName: String
    private var database: DiaryDb? = null
    private var referenceHelper: SupportSQLiteOpenHelper? = null

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        context = instrumentation.targetContext
        val suffix = UUID.randomUUID().toString().replace("-", "")
        roomDbName = "room-schema-$suffix.db"
        referenceDbName = "ref-schema-$suffix.db"
        context.deleteDatabase(roomDbName)
        context.deleteDatabase(referenceDbName)
    }

    @After
    fun tearDown() {
        database?.close()
        database = null
        referenceHelper?.close()
        referenceHelper = null
        context.deleteDatabase(roomDbName)
        context.deleteDatabase(referenceDbName)
    }

    @Test
    fun roomSchemaMatchesReferenceDdl() {
        val room = Room.databaseBuilder(context, DiaryDb::class.java, roomDbName).build()
        database = room
        val roomSqlite = room.openHelper.writableDatabase

        assertEquals(3, roomSqlite.version)
        assertEquals(1, pragmaInt(roomSqlite, "PRAGMA foreign_keys"))

        referenceHelper = createReferenceDatabase()
        val referenceSqlite = referenceHelper!!.writableDatabase
        MIGRATION_2_3.migrate(referenceSqlite)

        assertEquals(EXPECTED_TABLES, tableNames(referenceSqlite))
        assertEquals(EXPECTED_TABLES, tableNames(roomSqlite))
        for (table in EXPECTED_TABLES) {
            assertEquals("columns of $table", columns(referenceSqlite, table), columns(roomSqlite, table))
            assertEquals(
                "foreign keys of $table",
                foreignKeys(referenceSqlite, table),
                foreignKeys(roomSqlite, table),
            )
            assertEquals("indices of $table", indices(referenceSqlite, table), indices(roomSqlite, table))
        }
        assertAuditClean(roomSqlite)
        assertForeignKeysClean(roomSqlite)
        assertEquals(listOf("ok"), integrityCheck(roomSqlite))
    }

    @Test
    fun exportedSchemaJsonDescribesAllSixTables() {
        val schema = JSONObject(readTestAsset("dev.localdiary.app.data.db.DiaryDb/3.json"))
        assertEquals(1, schema.getInt("formatVersion"))
        val databaseJson = schema.getJSONObject("database")
        assertEquals(3, databaseJson.getInt("version"))
        val entities = databaseJson.getJSONArray("entities")
        val tableNames = buildSet {
            for (index in 0 until entities.length()) {
                add(entities.getJSONObject(index).getString("tableName"))
            }
        }
        assertEquals(EXPECTED_TABLES.toSet(), tableNames)
        assertTrue(schema.toString().contains("uq_draft"))
        assertTrue(schema.toString().contains("ix_anchor_chapter"))
    }

    @Test
    fun baselineDataSurvivesReopenAndPassesAudits() {
        val first = Room.databaseBuilder(context, DiaryDb::class.java, roomDbName).build()
        try {
            runBlocking { insertValidBaseline(first) }
        } finally {
            first.close()
        }

        val reopened = Room.databaseBuilder(context, DiaryDb::class.java, roomDbName).build()
        database = reopened
        val sqlite = reopened.openHelper.writableDatabase

        runBlocking {
            assertEquals("山路", reopened.bookDao().getById(BASELINE_BOOK_ID)?.title)
            assertEquals(
                BASELINE_ENTRY_ID,
                reopened.documentDao().getById(BASELINE_CHAPTER_ID)?.sourceId,
            )
            assertEquals(
                listOf(BASELINE_ENTRY_ID),
                reopened.documentDao().timeline(null, null, null).map { it.id },
            )
            assertEquals(
                listOf("2026-12-16" to 1),
                reopened.documentDao().month("2026-12-01", "2027-01-01")
                    .map { it.diaryDate to it.total },
            )
            assertEquals(
                listOf("work", "生活"),
                reopened.documentTagDao().tagsOf(BASELINE_ENTRY_ID),
            )
            assertEquals(
                listOf("work", "生活"),
                reopened.documentTagDao().tagsOf(BASELINE_CHAPTER_ID),
            )
            assertEquals(1, reopened.documentImageDao().imagesOf(BASELINE_ENTRY_ID).size)
            assertEquals(1, reopened.documentImageDao().imagesOf(BASELINE_CHAPTER_ID).size)
            assertEquals(TEST_SHA, reopened.assetDao().getById(TEST_SHA)?.sha256)
            assertEquals(1, reopened.anchorDao().get(BASELINE_BOOK_ID, "PROGRESS")?.block)
            assertEquals(emptyList<String>(), reopened.assetDao().orphanAssets())
            assertEquals(BASELINE_DRAFT_ID, reopened.documentDao().getById(BASELINE_DRAFT_ID)?.id)
        }

        assertEquals(3, sqlite.version)
        assertAuditClean(sqlite)
        assertForeignKeysClean(sqlite)
        assertEquals(listOf("ok"), integrityCheck(sqlite))
    }

    @Test
    fun migrationRekeysDraftsWithoutBreakingLinksOrMergingCollisions() {
        val collision = UUID.randomUUID().toString()
        val old = "draft-$collision"
        val draft = UUID.randomUUID().toString()
        val book = UUID.randomUUID().toString()
        val chapter = UUID.randomUUID().toString()
        createReferenceDatabase().use { helper ->
            val db = helper.writableDatabase
            db.execSQL("PRAGMA foreign_keys = ON")
            for ((id, body) in listOf(collision to "另一篇", old to "正文", "draft-$draft" to "修改", chapter to "快照")) {
                db.execSQL(
                    """INSERT INTO document(id,kind,diary_date,minute,zone_id,title,body,favorite,created_ms,updated_ms,revision)
                    VALUES(?,'ENTRY','2026-12-16',32,'UTC','',?,0,5,5,1)""", arrayOf(id, body),
                )
            }
            db.execSQL("UPDATE document SET kind='DRAFT',draft_of=?,base_revision=1 WHERE id=?", arrayOf(old, "draft-$draft"))
            db.execSQL("INSERT INTO book VALUES (?, '测试', 'INK', 5)", arrayOf(book))
            db.execSQL("UPDATE document SET kind='CHAPTER',book_id=?,ordinal=0,source_id=? WHERE id=?",
                arrayOf(book, old, chapter))
            db.execSQL("INSERT INTO document_tag VALUES (?, '旅行')", arrayOf(old))
            db.execSQL("INSERT INTO asset VALUES (?, 'image/jpeg', 1, 1, 1)", arrayOf(TEST_SHA))
            db.execSQL("INSERT INTO document_image VALUES (?, 0, ?)", arrayOf("draft-$draft", TEST_SHA))
            db.execSQL("INSERT INTO anchor VALUES (?, 'PROGRESS', 0, 0, 0, 5)", arrayOf(book))
        }
        val migrated = Room.databaseBuilder(context, DiaryDb::class.java, referenceDbName)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()
        database = migrated
        runBlocking {
            val docs = migrated.documentDao()
            val target = docs.getById(draft)!!.draftOf!!
            assertEquals(4, UUID.fromString(target).version())
            assertEquals("正文", docs.getById(target)!!.body)
            assertEquals("另一篇", docs.getById(collision)!!.body)
            assertEquals("修改", docs.getById(draft)!!.body)
            assertEquals(listOf("旅行"), migrated.documentTagDao().tagsOf(target))
            val photo = migrated.documentImageDao().imagesOf(draft).single()
            assertEquals(TEST_SHA, photo.sha256)
            assertEquals(null, photo.offset16)
            assertEquals("", photo.caption)
            assertEquals(target, docs.getById(chapter)!!.sourceId)
            assertEquals(0, migrated.anchorDao().get(book, "PROGRESS")!!.block)
            assertEquals(null, docs.getById(old))
        }
        assertForeignKeysClean(migrated.openHelper.writableDatabase)
    }

    private fun createReferenceDatabase(): SupportSQLiteOpenHelper {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(referenceDbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(1) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            executeDdlScript(db, readTestAsset("schema-v1.sql"))
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) {
                            throw AssertionError("unexpected upgrade $oldVersion -> $newVersion")
                        }
                    },
                )
                .build(),
        )
        helper.writableDatabase
        return helper
    }

    private fun executeDdlScript(db: SupportSQLiteDatabase, script: String) {
        val withoutComments = script.lineSequence()
            .filterNot { it.trimStart().startsWith("--") }
            .joinToString("\n")
        for (rawStatement in withoutComments.split(';')) {
            val statement = rawStatement.trim()
            if (statement.isEmpty()) continue
            if (statement.equals("BEGIN", ignoreCase = true)) continue
            if (statement.equals("COMMIT", ignoreCase = true)) continue
            if (statement.startsWith("PRAGMA user_version", ignoreCase = true)) continue
            if (statement.startsWith("PRAGMA foreign_keys", ignoreCase = true)) continue
            db.execSQL(statement)
        }
    }

    private fun tableNames(db: SupportSQLiteDatabase): List<String> =
        db.query(
            """
            SELECT name FROM sqlite_master
            WHERE type='table'
             AND name NOT LIKE 'sqlite_%'
             AND name NOT IN ('android_metadata', 'room_master_table')
            ORDER BY name
            """.trimIndent(),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.getString(0))
            }
        }

    private fun columns(db: SupportSQLiteDatabase, table: String): List<ColumnInfo> =
        db.query("PRAGMA table_info(`$table`)").use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        ColumnInfo(
                            cid = cursor.getInt(cursor.getColumnIndexOrThrow("cid")),
                            name = cursor.getString(cursor.getColumnIndexOrThrow("name")),
                            type = cursor.getString(cursor.getColumnIndexOrThrow("type")),
                            notNull = cursor.getInt(cursor.getColumnIndexOrThrow("notnull")) != 0,
                            defaultValue = cursor.getStringOrNull("dflt_value"),
                            primaryKeyPosition = cursor.getInt(cursor.getColumnIndexOrThrow("pk")),
                        ),
                    )
                }
            }
        }

    private fun foreignKeys(db: SupportSQLiteDatabase, table: String): List<ForeignKeyInfo> =
        db.query("PRAGMA foreign_key_list(`$table`)").use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        ForeignKeyInfo(
                            table = cursor.getString(cursor.getColumnIndexOrThrow("table")),
                            from = cursor.getString(cursor.getColumnIndexOrThrow("from")),
                            to = cursor.getString(cursor.getColumnIndexOrThrow("to")),
                            onUpdate = cursor.getString(cursor.getColumnIndexOrThrow("on_update")),
                            onDelete = cursor.getString(cursor.getColumnIndexOrThrow("on_delete")),
                        ),
                    )
                }
            }
        }.sortedWith(compareBy({ it.from }, { it.table }, { it.to }, { it.onDelete }))

    private fun indices(db: SupportSQLiteDatabase, table: String): List<IndexInfo> =
        db.query("PRAGMA index_list(`$table`)").use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val name = cursor.getString(cursor.getColumnIndexOrThrow("name"))
                    if (name.startsWith("sqlite_autoindex_")) continue
                    add(
                        IndexInfo(
                            name = name,
                            unique = cursor.getInt(cursor.getColumnIndexOrThrow("unique")) != 0,
                            origin = cursor.getString(cursor.getColumnIndexOrThrow("origin")),
                            partial = cursor.getInt(cursor.getColumnIndexOrThrow("partial")) != 0,
                            columns = indexColumns(db, name),
                        ),
                    )
                }
            }
        }.sortedBy { it.name }

    private fun indexColumns(db: SupportSQLiteDatabase, indexName: String): List<String> =
        db.query("PRAGMA index_info(`$indexName`)").use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(cursor.getString(cursor.getColumnIndexOrThrow("name")))
                }
            }
        }

    private fun assertAuditClean(db: SupportSQLiteDatabase) {
        val auditSql = readTestAsset("audit.sql").trim().removeSuffix(";")
        val problems = db.query(auditSql).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add("${cursor.getString(0)}:${cursor.getString(1)}")
                }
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

    private fun pragmaInt(db: SupportSQLiteDatabase, sql: String): Int =
        db.query(sql).use { cursor ->
            if (!cursor.moveToFirst()) fail("no result for $sql")
            cursor.getInt(0)
        }

    private fun android.database.Cursor.getStringOrNull(column: String): String? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getString(index)
    }

    private fun readTestAsset(name: String): String =
        InstrumentationRegistry.getInstrumentation().context.assets
            .open(name)
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }

    private data class ColumnInfo(
        val cid: Int,
        val name: String,
        val type: String,
        val notNull: Boolean,
        val defaultValue: String?,
        val primaryKeyPosition: Int,
    )

    private data class ForeignKeyInfo(
        val table: String,
        val from: String,
        val to: String,
        val onUpdate: String,
        val onDelete: String,
    )

    private data class IndexInfo(
        val name: String,
        val unique: Boolean,
        val origin: String,
        val partial: Boolean,
        val columns: List<String>,
    )

    private companion object {
        val EXPECTED_TABLES = listOf(
            "anchor",
            "asset",
            "book",
            "document",
            "document_image",
            "document_tag",
        )
    }
}
