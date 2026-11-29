package app.autoattend.domain.schedule

import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

object NextAlarmCalculator {
    /**
     * Next UTC instant when [hour]:[minute] occurs in [zone] strictly after [nowMillis].
     * Wall-clock time is the source of truth, so a time-zone change moves the alarm.
     * DST gaps resolve forward. DST overlaps keep the earlier instant when it is still ahead,
     * otherwise the later one.
     */
    fun nextTriggerMillis(hour: Int, minute: Int, nowMillis: Long, zone: ZoneId): Long {
        require(hour in 0..23) { "hour" }
        require(minute in 0..59) { "minute" }
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val candidates = listOf(now.toLocalDate(), now.toLocalDate().plusDays(1), now.toLocalDate().plusDays(2))
            .flatMap { date -> occurrences(date, hour, minute, zone) }
            .map { it.toInstant() }
            .filter { it.toEpochMilli() > nowMillis }
            .sorted()
        return candidates.first().toEpochMilli()
    }

    private fun occurrences(date: java.time.LocalDate, hour: Int, minute: Int, zone: ZoneId): List<ZonedDateTime> {
        val local = LocalDateTime.of(date, LocalTime.of(hour, minute))
        val offsets = zone.rules.getValidOffsets(local)
        if (offsets.isEmpty()) {
            return listOf(local.atZone(zone))
        }
        return offsets.map { offset -> ZonedDateTime.ofStrict(local, offset, zone) }
    }
}
