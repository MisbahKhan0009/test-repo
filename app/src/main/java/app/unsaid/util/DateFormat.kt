package app.unsaid.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Presentation uses device-local time; storage is UTC epoch millis. */
object DateLabels {
    fun group(epochMs: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
        val d = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return when {
            d == today -> "Today"
            d == today.minusDays(1) -> "Yesterday"
            d.year == today.year -> d.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", locale))
            else -> d.format(DateTimeFormatter.ofPattern("d MMMM yyyy", locale))
        }
    }

    fun time(epochMs: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        Instant.ofEpochMilli(epochMs).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm", locale))

    fun full(epochMs: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        Instant.ofEpochMilli(epochMs).atZone(zone).format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy · HH:mm", locale))

    fun startOfDay(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Long = date.atStartOfDay(zone).toInstant().toEpochMilli()

    fun duration(ms: Long): String {
        val s = ms / 1000
        return "%d:%02d".format(s / 60, s % 60)
    }

    fun spokenDuration(ms: Long): String {
        val s = ms / 1000
        val m = s / 60
        return buildString {
            if (m > 0) append("$m minute${if (m == 1L) "" else "s"} ")
            append("${s % 60} second${if (s % 60 == 1L) "" else "s"}")
        }
    }
}
