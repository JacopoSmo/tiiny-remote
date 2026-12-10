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
