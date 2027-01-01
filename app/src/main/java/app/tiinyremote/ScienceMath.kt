package app.tiinyremote

/**
 * The Science test's own reckoning (5.8.153): what a model is still to be asked, its row in the statistics, and what
 * a tap asks. The questions are asked through the Quality test's machinery ([QualityMath.SCIENCE_SET]); a right
 * answer is kept there as 10, a wrong one as 1, one that doesn't count has no mark.
 */
object ScienceMath {
    /** A clear gap between two models: this many right answers or more (his choice A of 29 Dec 2026). Below it they are tied. */
    const val GAP = 3

    /** A model sent to the NAS waits this long for its result before it can be sent again. */
    const val SENT_MS = 24 * 3600_000L

    /**
     * The marks with the job [jobId]'s models (their test names) on them (5.9.1: each job's are kept under its id, so
     * taking it out of the queue can take them back). [sent]: test name → when; [jobs]: job → its test names. Marks
     * older than [SENT_MS] do nothing any more and go, and with them the jobs none of whose models is marked.
     */
    fun marked(sent: org.json.JSONObject, jobs: org.json.JSONObject, jobId: String, names: List<String>, now: Long): Pair<org.json.JSONObject, org.json.JSONObject> {
        for (k in sent.keys().asSequence().toList()) if (now - sent.optLong(k) > SENT_MS) sent.remove(k)
        for (n in names) sent.put(n, now)
        for (j in jobs.keys().asSequence().toList()) if (namesOf(jobs, j).none { sent.has(it) }) jobs.remove(j)
        jobs.put(jobId, org.json.JSONArray(names))
        return sent to jobs
    }

    /** The marks without the job [jobId]'s: null when it has none. A model another job asks too keeps its mark. */
    fun unmarked(sent: org.json.JSONObject, jobs: org.json.JSONObject, jobId: String): Pair<org.json.JSONObject, org.json.JSONObject>? {
        val mine = namesOf(jobs, jobId).ifEmpty { return null }
        jobs.remove(jobId)
        val others = jobs.keys().asSequence().flatMap { namesOf(jobs, it).asSequence() }.toSet()
        for (n in mine) if (n !in others) sent.remove(n)
        return sent to jobs
    }

    private fun namesOf(jobs: org.json.JSONObject, id: String): List<String> =
        jobs.optJSONArray(id)?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()

    private val ids get() = ScienceBank.ITEMS.map { it.taskId }

    /** The questions (task ids) the newest result [last] has no mark for; all of them without a result. */
    fun open(last: QualityRecord?): List<String> = ids.filter { last?.perTask?.get(it)?.isNaN() != false }

    /** One model's newest result. [current]: it holds an answer to one at least of the questions added in 5.8.153. */
    class Row(val model: String, val right: Int, val wrong: List<String>, val open: List<String>, val at: Long, val secs: Double, val current: Boolean)

    fun row(r: QualityRecord): Row {
        val marked = ScienceBank.ITEMS.mapNotNull { i -> r.perTask[i.taskId]?.takeIf { !it.isNaN() }?.let { i.id to it } }
        return Row(
            r.model, marked.count { it.second >= 10.0 }, marked.filter { it.second < 10.0 }.map { it.first },
            ScienceBank.ITEMS.map { it.id }.filter { id -> marked.none { it.first == id } }, r.at, r.secs, marked.any { it.first in ScienceBank.ADDED },
        )
    }

    /** "45 right of 50 counted". */
    fun rightSaid(r: Row): String = "${r.right} right of ${ScienceBank.ITEMS.size - r.open.size} counted"

    /** Every model's newest result, the most right first; among equals the quicker, then by name. */
    fun rows(history: List<QualityRecord>): List<Row> = history.filter { QualityMath.isScience(it.set) && !it.average.isNaN() }
        .groupBy { it.model }.values.map { l -> row(l.maxBy { it.at }) }
        .sortedWith(compareByDescending<Row> { it.right }.thenBy { if (it.secs.isNaN()) Double.MAX_VALUE else it.secs }.thenBy { it.model })

    /**
     * What a tap asks. [part]: the models (ids) with a result that lacks some questions; they answer [partTasks] alone,
     * and their other answers stay. [full]: the models that answer every question: no result yet, or one with nothing
     * open (asked anew). One tap sends one job: [part] first.
     */
    class Plan(val part: List<String>, val partTasks: List<String>, val full: List<String>)

    /** [chosen]: each model's id with its newest result that still counts (null: none). */
    fun plan(chosen: List<Pair<String, QualityRecord?>>): Plan {
        val owing = chosen.mapNotNull { (id, r) -> r?.let { open(it) }?.takeIf { it.isNotEmpty() && it.size < ids.size }?.let { id to it } }
        val part = owing.map { it.first }
        return Plan(part, ids.filter { t -> owing.any { t in it.second } }, chosen.map { it.first }.filter { it !in part })
    }

    /** The line above the start button: what a tap would do now. [waiting]: chosen models already sent to the NAS. */
    fun said(p: Plan, waiting: Int): String {
        val total = ScienceBank.ITEMS.size
        fun models(n: Int) = "$n ${if (n == 1) "model answers" else "models answer"}"
        val wait = if (waiting == 0) "" else " " + (if (waiting == 1) "1 chosen model is" else "$waiting chosen models are") + " at the NAS already and not sent again."
        return when {
            p.part.isEmpty() && p.full.isEmpty() -> if (waiting == 0) "" else wait.trim()
            p.part.isEmpty() -> "A tap now: ${models(p.full.size)} all $total questions.$wait"
            else -> "A tap now: ${models(p.part.size)} the ${p.partTasks.size} open ${if (p.partTasks.size == 1) "question" else "questions"}; the other answers stay." +
                (if (p.full.isEmpty()) "" else " The next tap sends the other ${if (p.full.size == 1) "model" else "${p.full.size} models"}, for all $total.") + wait
        }
    }

    /** The first row in a line, for the part's heading and the Start tile: a result of fewer questions says so. */
    fun best(rows: List<Row>): String? = rows.firstOrNull()?.let { "Most right: ${it.model}, ${it.right} of ${ScienceBank.ITEMS.size - it.open.size} counted" }

    /** The statistics as text, to share. */
    fun text(rows: List<Row>): String = buildString {
        val total = ScienceBank.ITEMS.size
        append("Science test: $total questions with one right number each, checked by the app. Newest result per model.\n")
        if (rows.isEmpty()) append("(none yet)\n")
        for (r in rows) {
            append(r.model).append(": ").append(r.right).append(" right of ").append(total - r.open.size).append(" counted")
            if (r.wrong.isNotEmpty()) append(" · wrong: ").append(r.wrong.joinToString(", "))
            if (r.open.isNotEmpty()) append(" · open: ").append(if (r.open.size > 12) "${r.open.size} questions" else r.open.joinToString(", "))
            if (!r.secs.isNaN()) append(" · ").append(SpeedMath.f(r.secs)).append(" s per answer")
            append('\n')
        }
        append("A clear gap is $GAP right answers or more; below that two models are tied.\n")
    }
}
