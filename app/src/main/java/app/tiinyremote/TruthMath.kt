package app.tiinyremote

/**
 * The Truth test's own reckoning (5.8.161): a model's row in the statistics and the words around it. The questions
 * are asked and marked through the Quality test's machinery ([QualityMath.TRUTH_SET]); the grader is told to give 10
 * for right and 1 for wrong, and a mark of [RIGHT_FROM] or more counts as right (a grader that rates all the same).
 * No Android in this file: the automated tests check it on every build.
 */
object TruthMath {
    /** A mark from here on counts as right. */
    const val RIGHT_FROM = 6.0

    /**
     * One model's newest result. [kinds]: per kind, right and counted. [wrong], [open]: the items' ids, in the bank's
     * order. [whys]: the grader's short reason per wrong item (id), where one was kept.
     */
    class Row(
        val model: String, val right: Int, val kinds: Map<TruthBank.Kind, Pair<Int, Int>>, val wrong: List<String>, val open: List<String>,
        val at: Long, val secs: Double, val judge: String, val whys: Map<String, String>,
        /** The items answered without thinking (✱): the thinking used up its room, in the bank's order. */
        val noThink: List<String> = emptyList(),
    ) {
        val counted get() = right + wrong.size
    }

    fun row(r: QualityRecord): Row {
        val marked = TruthBank.ITEMS.mapNotNull { i -> r.perTask[i.taskId]?.takeIf { !it.isNaN() }?.let { i to (it >= RIGHT_FROM) } }
        val wrong = marked.filter { !it.second }.map { it.first }
        return Row(
            r.model, marked.count { it.second },
            TruthBank.Kind.entries.associateWith { k -> marked.filter { it.first.kind == k }.let { l -> l.count { it.second } to l.size } },
            wrong.map { it.id }, TruthBank.ITEMS.filter { i -> marked.none { it.first.id == i.id } }.map { it.id },
            r.at, r.secs, r.judge, wrong.mapNotNull { i -> r.whys[i.taskId]?.takeIf { it.isNotBlank() }?.let { i.id to it } }.toMap(),
            TruthBank.ITEMS.filter { it.taskId in r.noThink }.map { it.id },
        )
    }

    /**
     * Who marks (5.8.163, his choice A of 31 Dec 2026): the [grader], and its own answers the [second]. When the grader
     * is the only model tested ([alone]) and there is a second, the second marks alone: else the grader marks all its
     * own answers first and none of those marks counts (26 minutes in the first run).
     */
    fun <T : Any> graders(grader: T, second: T?, alone: Boolean): Pair<T, T?> = if (alone && second != null) second to null else grader to second

    /** Every model's newest result, the most right first; among equals the quicker, then by name. */
    fun rows(history: List<QualityRecord>): List<Row> = history.filter { QualityMath.isTruth(it.set) && !it.average.isNaN() }
        .groupBy { it.model }.values.map { l -> row(l.maxBy { it.at }) }
        .sortedWith(compareByDescending<Row> { it.right }.thenBy { if (it.secs.isNaN()) Double.MAX_VALUE else it.secs }.thenBy { it.model })

    /** "34 right of 40 counted · invented 12/14 · false claims 13/14 · controls 9/12". */
    fun said(r: Row): String = "${r.right} right of ${r.counted} counted · " +
        TruthBank.Kind.entries.joinToString(" · ") { k -> r.kinds.getValue(k).let { (right, of) -> "${k.short} $right/$of" } } +
        if (r.noThink.isEmpty()) "" else " · ${r.noThink.size} without thinking ✱"

    /** "I12, I3, I8": what was answered without thinking, each with whether it was right. Empty: none. */
    fun noThinkSaid(r: Row): String = r.noThink.joinToString(", ") { id -> id + when (id) { in r.wrong -> " wrong"; in r.open -> " open"; else -> " right" } }

    /** A wrong item with its title: "F3 Lightning twice". */
    fun named(id: String): String = TruthBank.item(id)?.let { "${it.id} ${it.title}" } ?: id

    /** A wrong item for a row: with ✱ when it was answered without thinking. */
    fun named(id: String, r: Row): String = named(id) + if (id in r.noThink) " ✱" else ""

    /** The first row in a line, for the part's heading and the Start tile. */
    fun best(rows: List<Row>): String? = rows.firstOrNull()?.let { "Most right: ${it.model}, ${it.right} of ${it.counted} counted" }

    /** After a test: each model's line ("name: …", the most right first), then who marked. */
    fun summary(records: List<QualityRecord>, graders: String): String {
        val rs = rows(records)
        return rs.joinToString("\n") { r ->
            "${r.model}: " + (if (r.counted == 0) "no answer was marked" else said(r)) + (if (r.open.isEmpty()) "" else " · ${r.open.size} open") +
                (if (r.secs.isNaN()) "" else " · ${SpeedMath.f(r.secs)} s per answer")
        } + (if (rs.isEmpty()) "No answer was marked." else "") + "\nMarked right or wrong by $graders."
    }

    /** For the log, one line a model: what it got wrong and the grader's reason. Empty: nothing wrong. */
    fun wrongSaid(r: Row): String = r.wrong.joinToString(" | ") { id -> named(id, r) + (r.whys[id]?.let { ": $it" } ?: "") }

    /** The statistics as text, to share. */
    fun text(rows: List<Row>): String = buildString {
        append("Truth test: ${TruthBank.ITEMS.size} questions (${TruthBank.Kind.entries.joinToString(", ") { "${TruthBank.of(it).size} ${it.short}" }}), each answer marked right or wrong by a grader. Newest result per model.\n")
        if (rows.isEmpty()) append("(none yet)\n")
        for (r in rows) {
            append(r.model).append(": ").append(said(r))
            if (r.open.isNotEmpty()) append(" · open: ").append(if (r.open.size > 12) "${r.open.size} questions" else r.open.joinToString(", "))
            if (!r.secs.isNaN()) append(" · ").append(SpeedMath.f(r.secs)).append(" s per answer")
            if (r.judge.isNotBlank()) append(" · marked by ").append(r.judge)
            append('\n')
            if (r.noThink.isNotEmpty()) append("  ✱ without thinking (the thinking used up its room): ").append(noThinkSaid(r)).append('\n')
            for (id in r.wrong) append("  wrong: ").append(named(id, r)).append(r.whys[id]?.let { ": $it" } ?: "").append('\n')
        }
    }
}
