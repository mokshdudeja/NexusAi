package com.nexusai.app.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** "512 B", "491 MB", "1.1 GB". Uses one decimal for GB and MB under 10. */
fun formatBytes(bytes: Long): String {
    if (bytes < 0) return "0 B"
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "${kb.roundToInt()} KB"
    val mb = kb / 1024.0
    if (mb < 1024) {
        return if (mb < 9.95) String.format(Locale.US, "%.1f MB", mb).replace(".0 MB", " MB") else "${mb.roundToInt()} MB"
    }
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.1f GB", gb)
}

/** "Today 14:02", "Yesterday 09:10", "24 Dec 2026" for the history metadata line. */
fun formatRelativeTime(timestamp: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
    val time = Instant.ofEpochMilli(timestamp).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val date: LocalDate = time.toLocalDate()
    val clock = time.format(DateTimeFormatter.ofPattern("HH:mm", Locale.US))
    return when {
        date == today -> "Today $clock"
        date == today.minusDays(1) -> "Yesterday $clock"
        date.year == today.year -> time.format(DateTimeFormatter.ofPattern("d MMM", Locale.US))
        else -> time.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US))
    }
}

fun formatTemperature(value: Float): String = String.format(Locale.US, "%.1f", value)

fun formatPercent(fraction: Float): String = "${(fraction.coerceIn(0f, 1f) * 100f).roundToInt()}%"
