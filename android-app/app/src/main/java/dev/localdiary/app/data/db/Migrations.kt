package dev.localdiary.app.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.UUID

/** T05 used "draft-<uuid>" even after promotion to ENTRY. Room runs this in a transaction. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val ids = mutableSetOf<String>()
        db.query("SELECT id FROM document UNION SELECT source_id FROM document WHERE source_id IS NOT NULL").use {
            while (it.moveToNext()) ids.add(it.getString(0))
        }
        val legacy = ids.filter { it.startsWith("draft-") }
        if (legacy.isEmpty()) return

        // Keep both parent rows alive while moving references. No disabled FKs or cascading data loss.
        // Only entries and drafts were ever created by the v1 editor.
        db.execSQL("CREATE INDEX IF NOT EXISTS migration_source ON document(source_id)")
        for (old in legacy) {
            var id = old.removePrefix("draft-")
            val uuid = runCatching { UUID.fromString(id) }.getOrNull()
            if (uuid == null || uuid.version() != 4 || uuid.toString() != id || id in ids) {
                do { id = UUID.randomUUID().toString() } while (id in ids)
            }
            ids.add(id)
            val pair = arrayOf(id, old)
            db.execSQL(
                """INSERT INTO document(id,kind,diary_date,minute,zone_id,title,body,mood,place,
                   favorite,created_ms,updated_ms,revision,deleted_ms,base_revision)
                   SELECT ?,kind,diary_date,minute,zone_id,title,body,mood,place,
                   favorite,created_ms,updated_ms,revision,deleted_ms,base_revision
                   FROM document WHERE id=? AND kind IN ('ENTRY','DRAFT')""", pair,
            )
            db.execSQL("UPDATE document SET source_id=? WHERE source_id=?", pair)
            db.execSQL("UPDATE document SET draft_of=? WHERE draft_of=?", pair)
            db.execSQL("UPDATE document_tag SET document_id=? WHERE document_id=?", pair)
            db.execSQL("UPDATE document_image SET document_id=? WHERE document_id=?", pair)
            // uq_draft allows only one owner. Release the old slot before binding its replacement.
            val target = db.query("SELECT draft_of FROM document WHERE id=?", arrayOf(old)).use {
                if (it.moveToFirst()) it.getString(0) else null
            }
            db.execSQL("DELETE FROM document WHERE id=? AND kind IN ('ENTRY','DRAFT')", arrayOf(old))
            if (target != null) {
                db.execSQL("UPDATE document SET draft_of=? WHERE id=?", arrayOf(target, id))
            }
        }
        db.execSQL("DROP INDEX migration_source")
        db.query("PRAGMA foreign_key_check").use { check(!it.moveToFirst()) }
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE document_image ADD COLUMN offset16 INTEGER")
        db.execSQL("ALTER TABLE document_image ADD COLUMN caption TEXT NOT NULL DEFAULT ''")
    }
}
