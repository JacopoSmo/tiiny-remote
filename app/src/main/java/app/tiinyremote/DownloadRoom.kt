package app.tiinyremote

/**
 * One rule for every download question (5.8.44; the Store counted "tight" from 5 GB left and still let it start,
 * Recommended models refused from 2 GB left). Bigger than the room left: not started. It fits but leaves less than
 * [LEAVE_GB]: a red warning, and still yours to start. Free room unknown: no judgement.
 */
object DownloadRoom {
    const val LEAVE_GB = 5.0

    enum class Fit { UNKNOWN, FITS, TIGHT, TOO_BIG }

    fun fit(bytes: Long, freeGb: Double?): Fit {
        if (freeGb == null || bytes <= 0) return Fit.UNKNOWN
        val gb = bytes / 1e9
        return when {
            gb > freeGb -> Fit.TOO_BIG
            freeGb - gb < LEAVE_GB -> Fit.TIGHT
            else -> Fit.FITS
        }
    }

    const val TOO_BIG = "Not enough room on the Tiiny: delete a model you don't use first (Models)."
    const val WHY_OFF = "Bigger than the room left on the Tiiny."

    fun tight(bytes: Long, freeGb: Double): String =
        "It fits, but leaves about ${Math.round(freeGb - bytes / 1e9).coerceAtLeast(0)} GB free on the Tiiny: little room for the next update or model."
}
