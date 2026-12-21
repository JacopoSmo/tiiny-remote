package app.tiinyremote

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The days of the log (5.8.85): an entry shows only its time of day, so a log over several days could not be told
 * apart by day. Activity → Log now shows a heading where the day changes and keeps the day of the top entry in view;
 * a shared, copied or analysed log carries a line per day.
 */
internal object LogDays {
    fun dayOf(ms: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    /** On screen: "Today", "Yesterday", else "Sat 19 Dec"; with the year when it isn't this year's. */
    fun heading(day: LocalDate, today: LocalDate, locale: Locale): String = when {
        day == today -> "Today"
        day == today.minusDays(1) -> "Yesterday"
        day.year == today.year -> DateTimeFormatter.ofPattern("EEE d MMM", locale).format(day)
        else -> DateTimeFormatter.ofPattern("EEE d MMM yyyy", locale).format(day)
    }

    /** In a shared log: always the full date in English, "== Sat 19 Dec 2026 ==" (who reads it may do so another day). */
    fun line(day: LocalDate): String = "== " + DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH).format(day) + " =="

    /** Does a day's heading stand above entry [i] of [list]: above the first, and wherever the day differs from the entry before. */
    fun starts(list: List<LogEntry>, i: Int, zone: ZoneId = ZoneId.systemDefault()): Boolean =
        i == 0 || dayOf(list[i].ms, zone) != dayOf(list[i - 1].ms, zone)

    /** The entries as text, in the order given, a day's line above each run of one day's entries. */
    fun text(list: List<LogEntry>, zone: ZoneId = ZoneId.systemDefault(), entry: (LogEntry) -> String): String = buildString {
        list.forEachIndexed { i, e ->
            if (i > 0) append("\n\n")
            if (starts(list, i, zone)) append(line(dayOf(e.ms, zone))).append("\n\n")
            append(entry(e))
        }
    }
}
