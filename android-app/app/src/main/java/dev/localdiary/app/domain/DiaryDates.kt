package dev.localdiary.app.domain

import dev.localdiary.app.core.ClockProvider
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Date/time model shared by the editor, timeline and detail screens. */
object DiaryDates {
    val MIN_DATE: LocalDate = LocalDate.of(1, 1, 1)
    val MAX_DATE: LocalDate = LocalDate.of(9999, 12, 31)

    private val DATE_PATTERN = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    private val TIME_PATTERN = Regex("^(\\d{1,2}):(\\d{2})$")

    /** Strict ISO yyyy-MM-dd, limited to the years allowed by the product rules. */
    fun parseDate(text: String): LocalDate? {
        val value = text.trim()
        if (!DATE_PATTERN.matches(value)) return null
        val parsed = runCatching {
            LocalDate.parse(value, DateTimeFormatter.ISO_LOCAL_DATE)
        }.getOrNull() ?: return null
        return parsed.takeIf { it in MIN_DATE..MAX_DATE }
    }

    fun formatDate(date: LocalDate): String =
        date.format(DateTimeFormatter.ISO_LOCAL_DATE)

    /** Accepts HH:mm and H:mm; returns null for anything outside 0..1439. */
    fun parseMinute(text: String): Int? {
        val match = TIME_PATTERN.matchEntire(text.trim()) ?: return null
        val hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour * 60 + minute
    }

    fun formatMinute(minute: Int): String {
        require(minute in 0..1439) { "minute out of range: $minute" }
        return String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60)
    }

    fun defaultMinute(clockProvider: ClockProvider): Int {
        val time = clockProvider.now().atZone(clockProvider.zone()).toLocalTime()
        return time.hour * 60 + time.minute
    }
}
