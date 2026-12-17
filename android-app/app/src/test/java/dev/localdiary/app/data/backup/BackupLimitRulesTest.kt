package dev.localdiary.app.data.backup

import dev.localdiary.app.data.archive.ArchiveLimits
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupLimitRulesTest {
    @Test
    fun nearLimitCoversEveryArchiveLimitAtEightyPercent() {
        assertFalse(isBackupNearLimit(0, 0, 0, false))
        assertTrue(isBackupNearLimit(ArchiveLimits.ASSETS * 4 / 5, 0, 0, false))
        assertTrue(isBackupNearLimit(0, ArchiveLimits.TOTAL * 4 / 5, 0, false))
        assertTrue(isBackupNearLimit(0, ArchiveLimits.ZIP * 4 / 5, 0, false))
        assertTrue(isBackupNearLimit(0, 0, ArchiveLimits.RECORDS * 4 / 5, false))
        assertTrue(isBackupNearLimit(0, 0, null, true))
    }
}
