package app.autoattend.domain.format

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

fun formatClock(hour: Int, minute: Int, is24Hour: Boolean): String {
    if (is24Hour) return "%02d:%02d".format(hour, minute)
    val suffix = if (hour < 12) "AM" else "PM"
    val hour12 = when (val remainder = hour % 12) {
        0 -> 12
        else -> remainder
    }
    return "%d:%02d %s".format(hour12, minute, suffix)
}

fun formatCountdown(nowMillis: Long, targetMillis: Long?): String {
    if (targetMillis == null) return "Not scheduled"
    val delta = targetMillis - nowMillis
    if (delta <= 0L) return "Due now"
    val totalSeconds = delta / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return when {
        hours > 0L -> "%dh %02dm".format(hours, minutes)
        minutes > 0L -> "%dm %02ds".format(minutes, seconds)
        else -> "%ds".format(seconds)
    }
}

fun formatWhen(epochMillis: Long, zone: ZoneId, locale: Locale = Locale.US): String {
    val formatter = DateTimeFormatter.ofPattern("EEE, MMM d · h:mm a", locale)
    return formatter.format(Instant.ofEpochMilli(epochMillis).atZone(zone))
}

fun formatDayLabel(epochMillis: Long, nowMillis: Long, zone: ZoneId, is24Hour: Boolean): String {
    val whenZoned = Instant.ofEpochMilli(epochMillis).atZone(zone)
    val nowZoned = Instant.ofEpochMilli(nowMillis).atZone(zone)
    val clock = formatClock(whenZoned.hour, whenZoned.minute, is24Hour)
    val day = when (whenZoned.toLocalDate()) {
        nowZoned.toLocalDate() -> "Today"
        nowZoned.toLocalDate().plusDays(1) -> "Tomorrow"
        else -> whenZoned.dayOfWeek.name.lowercase().replaceFirstChar { it.titlecase(Locale.US) }
    }
    return "$day, $clock"
}
