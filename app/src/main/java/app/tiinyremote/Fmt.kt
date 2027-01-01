package app.tiinyremote

import java.util.Locale

/*
 * One place for what was written out many times (5.8.114): the day-and-time pattern (36 places), the number with one
 * decimal (five formatters), and durations (see Tools.fmtDuration, which the others now use).
 */

/** "26 Dec 09:39": a day and a time, the pattern used for every date with a time, on screen and in the log. */
internal const val DAY_TIME = "d MMM HH:mm"

/** [at] (ms) as day and time: in the phone's language on screen ([loc] = SCREEN), in English for the log and shared reports. */
internal fun dayTime(at: Long, loc: Locale = SCREEN): String = java.text.SimpleDateFormat(DAY_TIME, loc).format(java.util.Date(at))

/** One decimal, with a point whatever the phone's language; "—" for no value. */
internal fun n1(v: Double): String = if (v.isNaN()) "—" else String.format(Locale.ROOT, "%.1f", v)

/** Bytes as "3.4 GB" (5.9.1: one place; seven wrote it out themselves). */
internal fun gbOf(bytes: Long): String = n1(bytes / 1e9) + " GB"

/** A model's size in words, "?" where it isn't known. */
internal fun gbSize(bytes: Long): String = if (bytes <= 0) "?" else gbOf(bytes)
