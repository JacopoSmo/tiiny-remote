package app.tiinyremote

/**
 * Two texts line by line (5.8.25, Code → GitHub → 👁 Compare): ' ' in both, '-' only in [mine], '+' only in [theirs],
 * in reading order. The common start and end are set aside first; the middle is matched by the longest common run of
 * lines. A middle too big for the phone (over 4 million pairs) is shown as all of mine, then all of theirs.
 */
fun lineDiff(mine: List<String>, theirs: List<String>): List<Pair<Char, String>> {
    var head = 0
    while (head < mine.size && head < theirs.size && mine[head] == theirs[head]) head++
    var tail = 0
    while (tail < mine.size - head && tail < theirs.size - head && mine[mine.size - 1 - tail] == theirs[theirs.size - 1 - tail]) tail++
    val a = mine.subList(head, mine.size - tail)
    val b = theirs.subList(head, theirs.size - tail)
    val out = ArrayList<Pair<Char, String>>(mine.size + b.size)
    for (i in 0 until head) out += ' ' to mine[i]
    if (a.size.toLong() * b.size > 4_000_000L) {
        a.forEach { out += '-' to it }
        b.forEach { out += '+' to it }
    } else {
        // lcs[i][j]: the longest common run of a[i..] and b[j..].
        val lcs = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.size - 1 downTo 0) for (j in b.size - 1 downTo 0)
            lcs[i][j] = if (a[i] == b[j]) lcs[i + 1][j + 1] + 1 else maxOf(lcs[i + 1][j], lcs[i][j + 1])
        var i = 0
        var j = 0
        while (i < a.size && j < b.size) {
            when {
                a[i] == b[j] -> { out += ' ' to a[i]; i++; j++ }
                lcs[i + 1][j] >= lcs[i][j + 1] -> { out += '-' to a[i]; i++ }
                else -> { out += '+' to b[j]; j++ }
            }
        }
        while (i < a.size) out += '-' to a[i++]
        while (j < b.size) out += '+' to b[j++]
    }
    for (k in mine.size - tail until mine.size) out += ' ' to mine[k]
    return out
}

/**
 * What a change did to a file, for the eye (5.8.160): the lines that went and came, each with its number, and two
 * lines around them; the rest of the file is folded away ("⋯"). Shown in Code under "✎ edited path" (👁 Changes) and
 * in 👁 Compare with GitHub.
 */
object EditDiff {
    /** One line shown: [kind] ' ' in both, '-' gone, '+' new, '…' lines folded away; [no] its number (0 for '…'). */
    data class Line(val kind: Char, val no: Int, val text: String)

    /** The most lines kept of one change; a rewrite of a long file is cut there, and says so. */
    const val MOST = 1500
    private const val WIDEST = 2000

    /**
     * [pairs] (from [lineDiff]) with numbers and folded: a line only in the old text carries its number there, every
     * other line its number in the new text. [around]: lines kept before and after a change.
     */
    fun fold(pairs: List<Pair<Char, String>>, around: Int = 2, most: Int = MOST): List<Line> {
        val keep = BooleanArray(pairs.size)
        pairs.forEachIndexed { i, l -> if (l.first != ' ') for (k in maxOf(0, i - around)..minOf(pairs.size - 1, i + around)) keep[k] = true }
        val out = ArrayList<Line>()
        var old = 0
        var new = 0
        var gap = false
        for ((i, l) in pairs.withIndex()) {
            if (l.first != '+') old++
            if (l.first != '-') new++
            if (!keep[i]) { gap = true; continue }
            if (gap && out.isNotEmpty()) out += Line('…', 0, "⋯")
            gap = false
            if (out.size >= most) {
                out += Line('…', 0, "⋯ (the rest isn't shown: over $most lines)")
                return out
            }
            out += Line(l.first, if (l.first == '-') old else new, l.second.trimEnd('\r').take(WIDEST))
        }
        return out
    }

    /** What changed from [old] to [new]; empty when nothing did. A text missing (a new file, a deleted one) is "". */
    fun make(old: String, new: String): List<Line> {
        if (old == new) return emptyList()
        fun lines(t: String) = if (t.isEmpty()) emptyList() else t.removeSuffix("\n").split("\n")
        return fold(lineDiff(lines(old), lines(new)))
    }

    /** How a line's number is shown: "-12" gone, "+12" new, "12" in both, "⋯" folded. */
    fun label(l: Line): String = when (l.kind) { '-' -> "-${l.no}"; '+' -> "+${l.no}"; '…' -> "⋯"; else -> "${l.no}" }

    /** How many lines came and went, as "+3 −1". */
    fun count(lines: List<Line>): String = "+${lines.count { it.kind == '+' }} −${lines.count { it.kind == '-' }}"

    /** For keeping: one line each, "kind TAB number TAB text". */
    fun pack(lines: List<Line>): String = lines.joinToString("\n") { "${it.kind}\t${it.no}\t${it.text.replace("\n", " ")}" }

    fun unpack(text: String): List<Line> = text.split("\n").mapNotNull { row ->
        val p = row.split("\t", limit = 3)
        if (p.size < 3 || p[0].length != 1) null else Line(p[0][0], p[1].toIntOrNull() ?: return@mapNotNull null, p[2])
    }
}
