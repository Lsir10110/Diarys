package dev.localdiary.app.domain

import dev.localdiary.app.core.ClockProvider
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DiaryDatesTest {
    @Test
    fun parsesValidLeapDayAndRangeBoundaries() {
        assertEquals(LocalDate.of(2028, 2, 29), DiaryDates.parseDate("2028-02-29"))
        assertEquals(LocalDate.of(1, 1, 1), DiaryDates.parseDate("0001-01-01"))
        assertEquals(LocalDate.of(9999, 12, 31), DiaryDates.parseDate("9999-12-31"))
        assertEquals("0001-01-01", DiaryDates.formatDate(LocalDate.of(1, 1, 1)))
        assertEquals("2028-02-29", DiaryDates.formatDate(LocalDate.of(2028, 2, 29)))
    }

    @Test
    fun rejectsInvalidDatesAndNonIsoFormats() {
        assertNull(DiaryDates.parseDate("2027-02-29"))
        assertNull(DiaryDates.parseDate("0000-01-01"))
        assertNull(DiaryDates.parseDate("2028-2-9"))
        assertNull(DiaryDates.parseDate("2028-02-30"))
        assertNull(DiaryDates.parseDate("not-a-date"))
    }

    @Test
    fun parsesFormatsAndBoundsMinutes() {
        assertEquals(0, DiaryDates.parseMinute("00:00"))
        assertEquals(545, DiaryDates.parseMinute("9:05"))
        assertEquals(1439, DiaryDates.parseMinute("23:59"))
        assertEquals("09:05", DiaryDates.formatMinute(545))
        assertEquals("23:59", DiaryDates.formatMinute(1439))
        assertNull(DiaryDates.parseMinute("24:00"))
        assertNull(DiaryDates.parseMinute("12:60"))
        assertNull(DiaryDates.parseMinute("12:5"))
        assertNull(DiaryDates.parseMinute("noon"))
    }

    @Test
    fun defaultMinuteUsesInjectedClockAndZone() {
        val clock = object : ClockProvider {
            override fun now(): Instant = Instant.parse("2026-12-16T01:07:00Z")
            override fun zone(): ZoneId = ZoneId.of("Asia/Shanghai")
        }
        assertEquals(9 * 60 + 7, DiaryDates.defaultMinute(clock))
    }
}
