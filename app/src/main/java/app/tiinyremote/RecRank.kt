package app.tiinyremote

/**
 * Tests win (5.8.113, decided 23 Dec 2026): for the functions this Tiiny's own tests can rank, the recommended model
 * follows the newest results instead of the built-in set. The rules, as decided:
 *
 * 1. A tested model replaces the built-in pick only if the built-in pick was tested too and lost. An untested
 *    built-in pick stays: nothing here says it is worse.
 * 2. A tie band: within [BAND] marks (or [SPEED_BAND] of the speed) the built-in pick stays. Small differences are
 *    noise, and a pick that changes with every test helps nobody.
 * 3. One model for neighbouring functions where it is as good: the pick of "Chat, careful" also serves tools, long
 *    documents, describing and translating when it is within the band of the best there (and "Chat, fast" serves
 *    code), so fewer models have to be loaded.
 * 4. A result from an older version of its model doesn't count (the caller leaves those out).
 * 5. A floor for what is kept loaded: the decision model must fit beside a chat model and be right in at least
 *    [DECIDE_FLOOR] of its questions; the helper must reach [HELPER_FLOOR] in the hardest test and fit in [HELPER_NPU].
 * 6. Models made to drop their safety training are no picks, as in the built-in set and the review (you can still
 *    choose them by hand everywhere).
 *
 * Pure: what was measured comes in as [Tested], the picks go out as [Rec]s marked [Rec.tested].
 */
/**
 * The chapters of the Recommended models window (5.8.122): where a function's picks are from. First what this
 * Tiiny's tests chose, then what the set chose where tests could rank but agree or haven't measured, then the
 * functions no test ranks. Within a chapter the functions keep their order.
 */
object RecChapters {
    const val TESTS = "By your tests"
    const val AGREE = "From the set: not measured by your tests yet"
    const val UNRANKED = "From the set: no test ranks these"
    val ALL = listOf(TESTS, AGREE, UNRANKED)

    fun of(task: String, tested: Boolean): String = when {
        tested -> TESTS
        task in RecRank.RANKED -> AGREE
        else -> UNRANKED
    }

    /**
     * The functions in the order shown: by chapter, and inside a chapter A to Z by their title ([label]; 5.8.151, until
     * then in the set's inner order: chat, code, translating, images, sound…, which read as no order at all).
     * [tested]: functions with a pick by your tests.
     */
    fun sorted(tasks: List<String>, tested: Set<String>, label: (String) -> String = { it }): List<String> =
        tasks.sortedWith(compareBy<String> { ALL.indexOf(of(it, it in tested)) }.thenBy { label(it).lowercase() })
}

object RecRank {
    const val BAND = 0.3
    /** Marks are averages: 9.8 − 9.5 comes out a hair over 0.3, and exactly the band is still within it. */
    private const val HAIR = 1e-9
    const val SPEED_BAND = 0.10
    /** "Quality must stay close to the best" for the fast functions: at most this far behind the best mark. */
    const val CLOSE = 0.5
    const val DECIDE_FLOOR = 0.8
    const val HELPER_FLOOR = 8.0
    const val HELPER_NPU = 30.0
    /**
     * The Truth test breaks a tie for "Chat, careful" (5.8.164, his choice of 31 Dec 2026): among the models level in
     * quality (within [BAND] of the best mark), one with at least [TRUTH_MARGIN] more right than the set's pick takes the
     * place. Both need a result with at least [TRUTH_COUNTED] of the questions counted. The margin is a first choice,
     * not measured: one model had a result when it was set.
     */
    const val TRUTH_MARGIN = 4
    const val TRUTH_COUNTED = 36

    /** The functions the tests can rank; every other one keeps its built-in or reviewed pick ("not ranked by tests"). */
    val RANKED = listOf("chat", "chatfast", "code", "translate", "describe", "tools", "longdoc", "decide", "helper", "science")

    /** What was measured for one installed model, with results that still count. NaN or absent: not measured. */
    class Tested(
        val id: String, val name: String,
        /** The mark in the hardest test with results, and its marks per task (ids without the "q_" of a generated set). */
        val overall: Double = Double.NaN, val tasks: Map<String, Double> = emptyMap(),
        /** Tokens a second as the main model: chat and code (Speed tests). */
        val chatRate: Double = Double.NaN, val codeRate: Double = Double.NaN,
        /** The Translate table's mark. */
        val translate: Double = Double.NaN,
        /** The Decision test: share right (0 to 1), seconds a question, and whether it fits beside a chat model. */
        val decideRight: Double = Double.NaN, val decideSec: Double = Double.NaN, val decideFits: Boolean = false,
        /** Seconds for the helper's job as the small model of a pair, and its registered share of the NPU. */
        val helperJob: Double = Double.NaN, val npu: Double = Double.NaN,
        /** Its newest marks in the other tests with results (set id → overall and per task), for [closeElsewhere]. */
        val others: Map<String, Pair<Double, Map<String, Double>>> = emptyMap(),
        /**
         * The Science test (5.8.153): how many answers were right, and the seconds an answer. -1: no result that holds
         * one of the questions added in 5.8.153 (a result of the first 35 alone doesn't compare with one of all).
         */
        val scienceRight: Int = -1, val scienceSec: Double = Double.NaN,
        /** The Truth test (5.8.164): how many answers were right and how many counted. -1: no result that still counts. */
        val truthRight: Int = -1, val truthCounted: Int = 0,
    )

    /** The task marks a function is judged by (Reference ids; a generated set's "q_…" ids are folded onto them). */
    internal val MARKS = mapOf(
        "code" to listOf("code", "trace"), "describe" to listOf("image"),
        "tools" to listOf("toolcall", "tools", "notool"), "longdoc" to listOf("ledger", "needle", "memory"),
    )

    internal fun fold(perTask: Map<String, Double>): Map<String, Double> =
        perTask.filterValues { !it.isNaN() }.entries.groupBy({ it.key.removePrefix("q_") }, { it.value }).mapValues { it.value.average() }

    private fun mean(t: Tested, ids: List<String>): Double = ids.mapNotNull { t.tasks[it] }.let { if (it.isEmpty()) Double.NaN else it.average() }

    /** A function's quality mark for a model; NaN: not measured for it. */
    internal fun mark(task: String, t: Tested): Double = when (task) {
        "chat", "chatfast", "helper" -> t.overall
        "translate" -> t.translate
        else -> MARKS[task]?.let { mean(t, it) } ?: Double.NaN
    }

    /** The same mark in another test ([set], one of [Tested.others]); NaN: not measured there. */
    private fun markIn(task: String, t: Tested, set: String): Double = t.others[set]?.let { (overall, tasks) ->
        when (task) {
            "chat", "chatfast", "helper" -> overall
            else -> MARKS[task]?.mapNotNull { tasks[it] }?.takeIf { it.isNotEmpty() }?.average() ?: Double.NaN
        }
    } ?: Double.NaN

    /**
     * Is [current] close to the best mark for [task] in one of the other tests? (5.8.151.) The set's pick for a fast
     * function loses its place for quality only when it is more than [CLOSE] behind in the hardest test AND in every
     * other test that measured it. On 28 and 29 Dec 2026 "Chat, fast" changed five ways in a day: its pick stood at
     * 9.3 against a best of 9.8 in the Reference, on the line, and another build of the same model at 9.4; in the
     * newest set it was the other way round. One test on the line is not enough to change a pick.
     */
    internal fun closeElsewhere(task: String, current: Tested, all: List<Tested>): Boolean = current.others.keys.any { set ->
        val cur = markIn(task, current, set).takeIf { !it.isNaN() } ?: return@any false
        val top = all.map { markIn(task, it, set) }.filter { !it.isNaN() }.maxOrNull() ?: return@any false
        top - cur <= CLOSE + HAIR
    }

    private fun f(v: Double) = n1(v)

    /**
     * The picks the tests make: function → the model that takes the first place, with why. Only functions where a
     * tested model beat a tested built-in pick by more than the band appear; for all others the set's pick stands.
     * [base]: the set's picks per function, first pick first. [where]: the test the marks are from, in words.
     */
    fun picks(all: List<Tested>, base: Map<String, List<String>>, where: String): Map<String, Rec> {
        // Every tested model counts (5.8.114, his choice of 26 Dec 2026), also one with "abliterated", "heretic" or
        // "uncensored" in its id. Since 5.8.126 the review offers and may pick those too; the built-in set names none.
        val models = all
        val byId = models.associateBy { it.id }
        val out = LinkedHashMap<String, Rec>()

        /** The winner by quality: the best mark, unless the set's pick is within the band of it. */
        fun byMark(task: String, neighbour: String?): Rec? {
            val current = base[task]?.firstOrNull()?.let { byId[it] } ?: return null // rule 1: the set's pick wasn't tested
            val cur = mark(task, current).takeIf { !it.isNaN() } ?: return null
            val ranked = models.map { it to mark(task, it) }.filter { !it.second.isNaN() }.sortedWith(compareByDescending<Pair<Tested, Double>> { it.second }.thenBy { it.first.name })
            val (best, top) = ranked.firstOrNull() ?: return null
            if (top - cur <= BAND + HAIR) return null // rule 2
            // Rule 3: the neighbour's pick, when it is as good here.
            val near = neighbour?.let { n -> (out[n]?.id ?: base[n]?.firstOrNull())?.let { byId[it] } }?.takeIf { it.id != current.id }
            val nearMark = near?.let { mark(task, it) }?.takeIf { !it.isNaN() }
            val (who, got) = if (near != null && nearMark != null && top - nearMark <= BAND + HAIR) near to nearMark else best to top
            return Rec(task, who.id, "by your tests: ${f(got)} in ${whereOf(task, where)} (the set's pick ${current.name}: ${f(cur)})", tested = true)
        }

        /** The winner by speed among the models close to the best mark: for the fast functions. */
        fun bySpeed(task: String, rate: (Tested) -> Double, unit: String): Rec? {
            val current = base[task]?.firstOrNull()?.let { byId[it] } ?: return null
            val curRate = rate(current).takeIf { !it.isNaN() } ?: return null
            val marked = models.filter { !mark(task, it).isNaN() && !rate(it).isNaN() }
            val top = marked.maxOfOrNull { mark(task, it) } ?: return null
            val best = marked.filter { top - mark(task, it) <= CLOSE + HAIR }.maxWithOrNull(compareBy<Tested> { rate(it) }.thenByDescending { it.name }) ?: return null
            // The set's pick stays when it is close in quality (here, or in another test: closeElsewhere) and within the
            // speed band of the fastest.
            val close = top - mark(task, current) <= CLOSE + HAIR || closeElsewhere(task, current, models)
            if (best.id == current.id || (close && rate(best) <= curRate * (1 + SPEED_BAND) + HAIR)) return null
            return Rec(task, best.id, "by your tests: ${f(rate(best))} $unit at ${f(mark(task, best))} in $where (the set's pick ${current.name}: ${f(curRate)} at ${f(mark(task, current))})", tested = true)
        }

        byMark("chat", null)?.let { out["chat"] = it }
        // Level in quality: the Truth test may decide (only here, and only when the marks didn't).
        if ("chat" !in out) base["chat"]?.firstOrNull()?.let { byId[it] }?.let { current ->
            truthBest(models, current)?.let { best ->
                out["chat"] = Rec("chat", best.id, "by your tests: level in quality (${f(mark("chat", best))} against ${f(mark("chat", current))} in $where), " +
                    "and ${best.truthRight} against ${current.truthRight} right in the Truth test (the set's pick ${current.name})", tested = true)
            }
        }
        bySpeed("chatfast", { it.chatRate }, "tokens a second")?.let { out["chatfast"] = it }
        bySpeed("code", { it.codeRate }, "tokens a second at code")?.let { out["code"] = it }
        for (task in listOf("translate", "describe", "tools", "longdoc")) byMark(task, "chat")?.let { out[task] = it }

        // The decision model: among those that fit and pass the floor, the most right, then the quickest.
        base["decide"]?.firstOrNull()?.let { byId[it] }?.takeIf { !it.decideRight.isNaN() }?.let { current ->
            val best = models.filter { it.decideFits && it.decideRight >= DECIDE_FLOOR }
                .maxWithOrNull(compareBy<Tested> { it.decideRight }.thenByDescending { if (it.decideSec.isNaN()) Double.MAX_VALUE else it.decideSec })
            if (best != null && best.id != current.id && (best.decideRight - current.decideRight > 0.05 || !current.decideFits || current.decideRight < DECIDE_FLOOR))
                out["decide"] = Rec("decide", best.id, "by your tests: ${Math.round(best.decideRight * 100)}% right in the Decision test (the set's pick ${current.name}: ${Math.round(current.decideRight * 100)}%)", tested = true)
        }

        // Scientific work (5.8.153): the most right in the Science test. A clear gap is [ScienceMath.GAP] right answers;
        // inside it the models are tied, and the clearly quicker one goes first (the speed band, as for the helper).
        base["science"]?.firstOrNull()?.let { byId[it] }?.takeIf { it.scienceRight >= 0 }?.let { current ->
            scienceBest(models, current)?.let { best ->
                val total = ScienceBank.ITEMS.size
                out["science"] = Rec("science", best.id, if (best.scienceRight - current.scienceRight >= ScienceMath.GAP)
                    "by your tests: ${best.scienceRight} of $total right in the Science test (the set's pick ${current.name}: ${current.scienceRight})"
                else "by your tests: tied at the top of the Science test (${best.scienceRight} of $total right; the set's pick ${current.name}: ${current.scienceRight}) and quicker, ${f(best.scienceSec)} s an answer against ${f(current.scienceSec)}", tested = true)
            }
        }

        // The helper: quickest at its job among those that pass the floor and fit beside a main model.
        base["helper"]?.firstOrNull()?.let { byId[it] }?.takeIf { !it.helperJob.isNaN() }?.let { current ->
            val best = models.filter { !it.helperJob.isNaN() && it.overall >= HELPER_FLOOR && it.npu <= HELPER_NPU }.minWithOrNull(compareBy<Tested> { it.helperJob }.thenBy { it.name })
            if (best != null && best.id != current.id && best.helperJob < current.helperJob * (1 - SPEED_BAND))
                out["helper"] = Rec("helper", best.id, "by your tests: helper job ${f(best.helperJob)} s at ${f(best.overall)} in $where (the set's pick ${current.name}: ${f(current.helperJob)} s)", tested = true)
        }
        return out
    }

    /**
     * The model the Science test puts before [current] (the set's first pick, with a result); null: none. The models
     * within [ScienceMath.GAP] - 1 right answers of the most right are tied: among them the quickest wins, and it
     * replaces a tied [current] only when clearly quicker ([SPEED_BAND]). A [current] below the tied group gives way.
     */
    internal fun scienceBest(all: List<Tested>, current: Tested): Tested? {
        val tested = all.filter { it.scienceRight >= 0 }
        val most = tested.maxOfOrNull { it.scienceRight } ?: return null
        val top = tested.filter { most - it.scienceRight < ScienceMath.GAP }
        val quick = top.minWithOrNull(compareBy<Tested> { if (it.scienceSec.isNaN()) Double.MAX_VALUE else it.scienceSec }.thenByDescending { it.scienceRight }.thenBy { it.name }) ?: return null
        if (quick.id == current.id) return null
        if (current !in top) return quick
        return quick.takeIf { !it.scienceSec.isNaN() && !current.scienceSec.isNaN() && it.scienceSec < current.scienceSec * (1 - SPEED_BAND) }
    }

    /**
     * The model the Truth test puts before [current] for "Chat, careful" when quality doesn't decide; null: none.
     * Only when [current] is level with the best mark (within [BAND]); the candidates are the others level with it.
     * The one with the most right wins (then the better mark, then by name) if it has at least [TRUTH_MARGIN] more
     * right than [current]. A result with fewer than [TRUTH_COUNTED] counted doesn't take part, on either side.
     */
    internal fun truthBest(all: List<Tested>, current: Tested): Tested? {
        fun counts(t: Tested) = t.truthRight >= 0 && t.truthCounted >= TRUTH_COUNTED
        val cur = mark("chat", current).takeIf { !it.isNaN() } ?: return null
        if (!counts(current)) return null
        val top = all.map { mark("chat", it) }.filter { !it.isNaN() }.maxOrNull() ?: return null
        if (top - cur > BAND + HAIR) return null // quality decides (byMark)
        val best = all.filter { it.id != current.id && counts(it) && mark("chat", it).let { m -> !m.isNaN() && top - m <= BAND + HAIR } }
            .maxWithOrNull(compareBy<Tested> { it.truthRight }.thenBy { mark("chat", it) }.thenByDescending { it.name }) ?: return null
        return best.takeIf { it.truthRight - current.truthRight >= TRUTH_MARGIN }
    }

    /** Where a function's mark is from: the Translate test for translating, else the hardest Quality test ([where]). */
    internal fun whereOf(task: String, where: String) = if (task == "translate") "the Translate test" else where

    /**
     * The set's picks the tests have measured and left first (5.8.127): function → that pick, with today's figures.
     * Until then only a pick the tests CHANGED carried the mark and stood under "By your tests"; one they confirmed
     * stood with the unmeasured ones, under the set's older figures. [changed]: the functions [picks] gave another
     * model for. A pick the tests haven't measured in full for its function isn't here.
     */
    fun confirmed(all: List<Tested>, base: Map<String, List<String>>, where: String, changed: Set<String>): Map<String, Rec> {
        val byId = all.associateBy { it.id }
        val out = LinkedHashMap<String, Rec>()
        fun pick(task: String) = if (task in changed) null else base[task]?.firstOrNull()?.let { byId[it] }
        for (task in listOf("chat", "translate", "describe", "tools", "longdoc")) pick(task)?.let { c ->
            val m = mark(task, c).takeIf { !it.isNaN() } ?: return@let
            out[task] = Rec(task, c.id, "by your tests: ${f(m)} in ${whereOf(task, where)}; none you tested is clearly better", tested = true)
        }
        for ((task, rate, unit) in listOf(Triple("chatfast", { t: Tested -> t.chatRate }, "tokens a second"), Triple("code", { t: Tested -> t.codeRate }, "tokens a second at code"))) pick(task)?.let { c ->
            val m = mark(task, c).takeIf { !it.isNaN() } ?: return@let
            val r = rate(c).takeIf { !it.isNaN() } ?: return@let
            out[task] = Rec(task, c.id, "by your tests: ${f(r)} $unit at ${f(m)} in $where; none as good is clearly faster", tested = true)
        }
        pick("decide")?.takeIf { !it.decideRight.isNaN() }?.let { c ->
            out["decide"] = Rec("decide", c.id, "by your tests: ${Math.round(c.decideRight * 100)}% right in the Decision test; none that fits does clearly better", tested = true)
        }
        pick("science")?.takeIf { it.scienceRight >= 0 }?.let { c ->
            out["science"] = Rec("science", c.id, "by your tests: ${c.scienceRight} of ${ScienceBank.ITEMS.size} right in the Science test; none you tested is clearly better", tested = true)
        }
        pick("helper")?.takeIf { !it.helperJob.isNaN() }?.let { c ->
            out["helper"] = Rec("helper", c.id, "by your tests: helper job ${f(c.helperJob)} s" + (if (c.overall.isNaN()) "" else " at ${f(c.overall)} in $where") + "; none is clearly quicker", tested = true)
        }
        return out
    }

    /** The set as it is used: a function's tested pick first, then the set's own picks (never more than it had, and at least two). */
    fun merge(set: List<Rec>, tested: Map<String, Rec>): List<Rec> {
        if (tested.isEmpty()) return set
        val order = set.map { it.task }.distinct()
        return order.flatMap { task ->
            val own = set.filter { it.task == task }
            val t = tested[task] ?: return@flatMap own
            (listOf(t) + own.filter { it.id != t.id }).take(maxOf(2, own.size))
        }
    }

    /** The middle value; NaN for none. */
    internal fun middle(v: List<Double>): Double = v.filter { !it.isNaN() }.sorted().let { if (it.isEmpty()) Double.NaN else if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2 }
}
