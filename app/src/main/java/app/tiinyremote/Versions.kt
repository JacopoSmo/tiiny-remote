package app.tiinyremote

/**
 * Which of two versions is the newer (5.9.1: one comparer; the app's updates, What's new, the NAS agent and TiinyOS
 * each had their own). Number by number: 3.2.10 is newer than 3.2.9, 0.1.61 than 0.1.9, 3.2.0-exp.13 than 3.2.0-exp.12;
 * a number that is missing counts as 0.
 */
internal object Versions {
    private fun numbers(v: String): List<Long> = Regex("\\d+").findAll(v).map { it.value.toLongOrNull() ?: 0L }.toList()

    /** Above 0: [a] is the newer; below 0: [b] is; 0: the same. */
    fun compare(a: String, b: String): Int {
        val x = numbers(a)
        val y = numbers(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0L }.compareTo(y.getOrElse(i) { 0L })
            if (d != 0) return d
        }
        return 0
    }
}
