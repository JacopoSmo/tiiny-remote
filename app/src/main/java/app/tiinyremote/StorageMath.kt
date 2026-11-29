package app.tiinyremote

import org.json.JSONArray
import org.json.JSONObject

/**
 * Free and total storage from the Tiiny's /api/v1/sys/storage (TiinyOS 1.1.0; it replaced sys/status). Its exact form
 * isn't documented (TiinyOS 1.1.0 sends data.total_bytes, used_bytes and remaining_bytes; remaining is less than total
 * minus used, as some space is kept back), so this looks for the place that has a total and a used or free figure (the biggest, if there are
 * several disks), and reads the unit from the name (_bytes, _kb, _mb, _gb) or, without one, from the size.
 */
object StorageMath {

    /** (free GB, total GB), or null when no such figures are found. */
    fun freeAndTotalGb(o: JSONObject): Pair<Double, Double>? =
        candidates(o).maxByOrNull { it.second }

    private fun candidates(v: Any?): List<Pair<Double, Double>> = when (v) {
        is JSONObject -> listOfNotNull(pairOf(v)) + v.keys().asSequence().toList().flatMap { candidates(v.opt(it)) }
        is JSONArray -> (0 until v.length()).flatMap { candidates(v.opt(it)) }
        else -> emptyList()
    }

    private fun pairOf(o: JSONObject): Pair<Double, Double>? {
        fun find(vararg words: String): Double? = o.keys().asSequence()
            .firstOrNull { k -> val l = k.lowercase(); "percent" !in l && "pct" !in l && "ratio" !in l && words.any { l == it || l.startsWith(it + "_") || l.startsWith(it) && l.length - it.length <= 6 } && o.opt(k) is Number }
            ?.let { k -> gb(k, o.optDouble(k)) }
        val total = find("total", "size", "capacity") ?: return null
        if (total <= 0) return null
        val free = find("remaining", "free", "available", "avail") ?: find("used")?.let { (total - it).coerceAtLeast(0.0) } ?: return null
        return free to total
    }

    /** The figure in GB: the unit from the key's name, else from its size (a Tiiny holds 0.1 to a few TB). */
    internal fun gb(key: String, v: Double): Double {
        val k = key.lowercase()
        return when {
            k.endsWith("bytes") || k.endsWith("_b") -> v / 1e9
            k.endsWith("kb") -> v / 1e6
            k.endsWith("mb") -> v / 1e3
            k.endsWith("gb") -> v
            k.endsWith("tb") -> v * 1e3
            v > 1e10 -> v / 1e9   // bytes
            v > 1e5 -> v / 1e3    // MB
            else -> v             // GB
        }
    }

    /** The JSON's form for the log: keys and numbers, texts as "…" (no names or paths). */
    fun shape(v: Any?): String = when (v) {
        is JSONObject -> v.keys().asSequence().joinToString(", ", "{", "}") { "$it: ${shape(v.opt(it))}" }
        is JSONArray -> (0 until minOf(v.length(), 4)).joinToString(", ", "[", if (v.length() > 4) ", …]" else "]") { shape(v.opt(it)) }
        is Number, is Boolean -> v.toString()
        null, JSONObject.NULL -> "null"
        else -> "…"
    }
}
