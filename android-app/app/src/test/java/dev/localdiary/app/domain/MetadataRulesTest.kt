package dev.localdiary.app.domain

import org.junit.Assert.*
import org.junit.Test

class MetadataRulesTest {
    @Test fun tagsNormalizeOnceAndMatchSqliteBinaryOrdering() {
        val tags = listOf(" # e\u0301 ", "#é", "##a", " # ", "A", "a", "😀", "\uE000")
            .map(MetadataRules::tag).filter { it.isNotEmpty() }
        val sorted = MetadataRules.sortedTags(tags)
        assertEquals(listOf("#a", "A", "a", "é", "\uE000", "😀"), sorted)
        assertTrue(MetadataRules.valid("OTHER", null, sorted))
        assertNull(MetadataRules.place(" 　"))
    }

    @Test fun invalidMetadataAndOverlongSearchAreRejectedWithoutTruncating() {
        val ten = (1..10).map(Int::toString)
        assertTrue(MetadataRules.valid("CALM", "😀".repeat(40), ten))
        assertFalse(MetadataRules.valid(null, "😀".repeat(40) + "a", ten))
        assertFalse(MetadataRules.valid("unknown", null, ten))
        assertFalse(MetadataRules.valid(null, null, ten + "11"))
        assertTrue(MetadataRules.valid(null, null, listOf("😀".repeat(12))))
        for (value in listOf("😀".repeat(13), "\uD800", "a\tb", "a\u0000", "a\nb")) {
            assertFalse(MetadataRules.valid(null, null, listOf(value)))
        }
        assertTrue(MetadataRules.validLine("a".repeat(100), MetadataRules.MAX_QUERY))
        assertFalse(MetadataRules.validLine("a".repeat(101), MetadataRules.MAX_QUERY))
    }
}
