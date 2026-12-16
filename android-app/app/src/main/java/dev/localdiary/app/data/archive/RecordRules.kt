package dev.localdiary.app.data.archive

import dev.localdiary.app.domain.*
import dev.localdiary.app.domain.model.DraftSnapshot
import java.time.DateTimeException
import java.time.ZoneId

private val uuid = Regex("[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}")
private val covers = setOf("CLOTH", "CLOTH_GREEN", "CLOTH_RED")
internal val documentKinds = listOf("ENTRY", "DRAFT", "CHAPTER")

internal data class RecordKey(
    val table: Table,
    val id: String,
    val kind: Int = 0,
    val suffix: String = "",
) : Comparable<RecordKey> {
    override fun compareTo(other: RecordKey): Int {
        val primary = compareValuesBy(this, other, { it.table }, { it.kind }, { it.id })
        return if (primary != 0) primary else MetadataRules.binary.compare(suffix, other.suffix)
    }
}

internal fun RecordV1.checkedKey(): RecordKey = when (this) {
    is BookV1 -> {
        verify(uuid.matches(id) && title.isNotEmpty() && title == title.trim() &&
            MetadataRules.validLine(title, 40) && cover in covers)
        RecordKey(table, id)
    }
    is AssetV1 -> {
        verify(DraftRules.digest.matches(sha256) && (mime == "image/png" || mime == "image/jpeg"))
        verify(bytes in 1..16L * 1024 * 1024 && width in 1..2560 && height in 1..2560 &&
            width.toLong() * height <= 6_000_000, ArchiveIssue.LIMIT)
        RecordKey(table, sha256)
    }
    is DocumentV1 -> {
        verify(uuid.matches(id) && kind in documentKinds && revision > 0 && favorite in 0..1)
        verify(kind == "ENTRY" || (deletedMs == null && favorite == 0))
        if (kind == "CHAPTER") {
            verify(bookId != null && uuid.matches(bookId) && sourceId != null && uuid.matches(sourceId) &&
                ordinal != null && ordinal in 0..364)
        } else verify(bookId == null && sourceId == null && ordinal == null)
        if (draftOf != null || baseRevision != null) {
            verify(kind == "DRAFT" && draftOf != null && uuid.matches(draftOf) &&
                baseRevision != null && baseRevision > 0)
        }
        val date = DiaryDates.parseDate(diaryDate) ?: throw ArchiveRejected(ArchiveIssue.INVALID)
        verify(date.toString() == diaryDate && '\r' !in body)
        try {
            ZoneId.of(zoneId)
        } catch (_: DateTimeException) {
            throw ArchiveRejected(ArchiveIssue.INVALID)
        }
        verify(DraftRules.validationError(DraftSnapshot(title, body, date, minute, zoneId,
            mood = mood, place = place)) == null)
        RecordKey(table, id, documentKinds.indexOf(kind))
    }
    is DocumentTagV1 -> {
        verify(uuid.matches(documentId) && MetadataRules.valid(null, null, listOf(tag)))
        RecordKey(table, documentId, suffix = tag)
    }
    is DocumentImageV1 -> {
        verify(uuid.matches(documentId) && position in 0 until DraftRules.MAX_IMAGES &&
            DraftRules.digest.matches(sha256))
        RecordKey(table, documentId, suffix = position.toString())
    }
    is AnchorV1 -> {
        verify(uuid.matches(bookId) && (kind == "PROGRESS" || kind == "BOOKMARK") &&
            ordinal in 0..364 && block in 0..DraftRules.MAX_IMAGES &&
            offset16 >= 0 && (block == 0 || offset16 == 0))
        RecordKey(table, bookId, suffix = kind)
    }
}
