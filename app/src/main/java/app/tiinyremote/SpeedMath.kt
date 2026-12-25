package app.tiinyremote

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/*
 * The speed test's numbers, apart from how they are measured: the phone and the NAS agent both measure the same
 * raw values (SpeedRaw) and hand them here, so a result means the same wherever the test ran. No Android in this
 * file: the automated tests check it on every build.
 */

/**
 * One request as measured: tokens written and seconds taken; [decode]: the model's own writing speed (tok/s, without
 * the wait for the first word), when it reports it (NaN: it didn't).
 */
data class Took(val tokens: Int, val secs: Double, val decode: Double = Double.NaN) {
    val rate: Double get() = tokens / secs
}

/** One run of the speed test: each model alone, both at once, the helper twice at once, and the helper job (seconds). */
data class SpeedRun(
    val bigAlone: Took, val smallAlone: Took,
    val bigBoth: Took, val smallBoth: Took,
    val help1: Took, val help2: Took,
    val smallJob: Double, val bigJob: Double,
    /** The main model alone writing code (from 5.3.8; null before). */
    val bigCode: Took? = null,
)

/**
 * The repeated-start check of one model: seconds until the first word for a long text read fresh ([cold]), the very
 * same request again ([same]), and the same text with a new question at the end ([newEnd]). A server that keeps what
 * it read starts much sooner the second and third time.
 */
data class PrefixCheck(val model: String, val chars: Int, val cold: Double, val same: Double, val newEnd: Double)

/** Everything measured for one pair: its finished runs, how many runs were left out after errors, the start checks. */
data class SpeedRaw(
    val bigId: String, val bigName: String, val smallId: String, val smallName: String,
    val runs: List<SpeedRun>, val left: Int = 0, val prefix: List<PrefixCheck> = emptyList(),
)

/** One speed test, for History: the pair, its speeds alone, and how much sooner both (or the helper twice) finished at once. */
data class SpeedRecord(
    val at: Long, val big: String, val small: String, val runs: Int,
    val bigRate: Double, val smallRate: Double, val bothGain: Double, val helperGain: Double, val outliers: Int,
    /** Seconds for the helper job (condensing a chat): the helper, and the main model; NaN in tests before 4.6.3. */
    val smallJob: Double = Double.NaN, val bigJob: Double = Double.NaN,
    /** The main model's repeated start: first word fresh, and the same text again (seconds); NaN before 4.8.0. */
    val prefixCold: Double = Double.NaN, val prefixSame: Double = Double.NaN,
    /** Where it was measured: "phone" or "nas". */
    val by: String = "phone",
    /** The main model's speed writing code (tok/s); NaN before 5.3.9. */
    val bigCodeRate: Double = Double.NaN,
    /** The main model's own writing speed (its timings), prose and code; NaN when it sent none (or before 5.3.11). */
    val bigDecode: Double = Double.NaN, val bigCodeDecode: Double = Double.NaN,
    /** What may have skewed it ("NPU fault", "hot: 83 °C"); blank: nothing seen. */
    val note: String = "",
    /** How long the pair's test took (seconds; on the NAS with loading; NaN before 5.8.88). */
    val took: Double = Double.NaN,
    /**
     * The long prompt of the repeated-start check (5.8.101): its length in characters (0 before), and the helper's
     * first word after reading it fresh. With [prefixCold] that is how fast a model reads a long prompt.
     */
    val prefixChars: Int = 0, val smallPrefixCold: Double = Double.NaN,
) {
    /** Characters a second the main model read of the long prompt before its first word; NaN: not measured. */
    val bigReads: Double get() = SpeedMath.reads(prefixChars, prefixCold)
    val smallReads: Double get() = SpeedMath.reads(prefixChars, smallPrefixCold)

    fun json(): JSONObject = JSONObject().put("at", at).put("big", big).put("small", small).put("runs", runs)
        .putNum("big_rate", bigRate).putNum("small_rate", smallRate).putNum("both", bothGain).putNum("helper", helperGain).put("outliers", outliers)
        .put("by", by)
        .apply {
            if (note.isNotBlank()) put("note", note)
            if (!smallJob.isNaN()) put("small_job", smallJob)
            if (!bigJob.isNaN()) put("big_job", bigJob)
            if (!prefixCold.isNaN()) put("prefix_cold", prefixCold)
            if (!prefixSame.isNaN()) put("prefix_same", prefixSame)
            if (!bigCodeRate.isNaN()) put("big_code_rate", bigCodeRate)
            if (!bigDecode.isNaN()) put("big_decode", bigDecode)
            if (!bigCodeDecode.isNaN()) put("big_code_decode", bigCodeDecode)
            putNum("took", took)
            if (prefixChars > 0) put("prefix_chars", prefixChars)
            if (!smallPrefixCold.isNaN()) put("small_prefix_cold", smallPrefixCold)
        }

    companion object {
        fun from(o: JSONObject) = SpeedRecord(
            o.optLong("at"), o.optString("big"), o.optString("small"), o.optInt("runs", 1),
            o.optDouble("big_rate"), o.optDouble("small_rate"), o.optDouble("both"), o.optDouble("helper"), o.optInt("outliers"),
            o.optDouble("small_job"), o.optDouble("big_job"), o.optDouble("prefix_cold"), o.optDouble("prefix_same"),
            o.optString("by", "phone").ifBlank { "phone" }, note = o.optString("note"), bigCodeRate = o.optDouble("big_code_rate"),
            bigDecode = o.optDouble("big_decode"), bigCodeDecode = o.optDouble("big_code_decode"), took = o.optDouble("took"),
            prefixChars = o.optInt("prefix_chars"), smallPrefixCold = o.optDouble("small_prefix_cold"),
        )

        /**
         * What may have skewed a test, from the NAS's job result: an NPU fault during it, or a hot Tiiny (the hottest
         * sensor at [HOT_C] or more, when the Tiiny slows itself down). Blank: nothing.
         */
        fun noteOf(fault: Boolean, tempMax: Double): String = listOfNotNull(
            if (fault) "NPU fault" else null,
            if (!tempMax.isNaN() && tempMax >= HOT_C) "hot: ${Math.round(tempMax)} °C" else null,
        ).joinToString(" · ")

        /** From this hottest sensor reading on, a test counts as run hot (the agent waits before a job from here too). */
        const val HOT_C = 80.0
    }
}

/** A pair's analysed result: the record for History, the text shown, and each model's average speed alone. */
data class SpeedResult(val record: SpeedRecord, val text: String, val bigRate: Double, val smallRate: Double)

/**
 * A number into JSON only when it is one: Android's JSONObject refuses NaN and infinity with an exception, and one
 * such figure (a model whose answers all failed has no seconds) lost a whole test's results on saving (5.8.28). Every
 * reader takes a missing figure as NaN again.
 */
internal fun JSONObject.putNum(key: String, v: Double): JSONObject = apply { if (v.isFinite()) put(key, v) }

object SpeedMath {
    /** The helper condenses web pages only when it writes at least this much faster than the chat model. */
    const val PAGE_RULE = 1.25

    fun median(v: List<Double>): Double = v.sorted().let {
        if (it.isEmpty()) Double.NaN else if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2
    }

    /**
     * From 3 values on, clear outliers (a hiccup on the Tiiny, say) are left out, one at a time: a value more than
     * 3 robust standard deviations (MAD) from the median of the rest, and more than [floor] away. At least 3 values
     * stay: 1 can go of 3 or 4, 2 of 5. Returns (kept, left out).
     */
    fun clean(l: List<Double>, floor: Double): Pair<List<Double>, List<Double>> {
        var kept = l
        val out = ArrayList<Double>()
        val most = if (l.size < 3) 0 else maxOf(1, l.size - 3)
        while (out.size < most) {
            val m = median(kept)
            val mad = median(kept.map { kotlin.math.abs(it - m) }) * 1.4826
            val worst = kept.indices.maxByOrNull { kotlin.math.abs(kept[it] - m) } ?: break
            if (kotlin.math.abs(kept[worst] - m) <= maxOf(3 * mad, floor)) break
            out += kept[worst]
            kept = kept.filterIndexed { j, _ -> j != worst }
        }
        return kept to out
    }

    /** How much sooner (in %) two answers finished at once ([par] seconds) than one after the other ([seq] seconds). */
    fun gain(seq: Double, par: Double) = (1 - par / seq) * 100

    fun f(v: Double): String = if (v.isNaN()) "—" else String.format(Locale.ROOT, "%.1f", v)  // "—" (5.8.31: copied lines printed "NaN"; 5.8.87: the same dash as the tables)
    fun pct(v: Double) = "${Math.round(v)}%"

    /**
     * About how many minutes one pair's speed test takes with [runs] runs: one estimate for a single pair and a batch
     * (5.8.87: the page gave runs × 2 for one pair and runs × 3 + 2 a pair for a batch). The one measured figure: 6
     * pairs took 4,378 s on the NAS on 20 Dec, 12 minutes a pair (its number of runs isn't in the log).
     */
    fun pairMinutes(runs: Int): Long = runs * 3L + 2

    /** The text for a gain: worth it, a little, none, or slower. */
    fun verdictWord(p: Double): String = when {
        p >= 10 -> "${pct(p)} sooner: worth it"
        p >= 3 -> "${pct(p)} sooner: a little faster"
        p > -3 -> "no gain, the Tiiny takes them in turn"
        p > -5 -> "about the same"
        else -> "${pct(-p)} slower: better one after the other"
    }

    /**
     * Whether the Tiiny keeps what it read: the same start answered again at least 40% sooner than fresh (and at
     * least half a second), or null when it wasn't checked.
     */
    fun reuses(p: PrefixCheck): Boolean = p.cold - p.same >= maxOf(0.5, p.cold * 0.4)

    /**
     * How fast a long prompt is read (5.8.101): its characters over the seconds until the first word, read fresh.
     * Characters, not tokens: the first word comes before the Tiiny says how many tokens it counted. NaN: not measured.
     */
    fun reads(chars: Int, cold: Double): Double = if (chars <= 0 || cold.isNaN() || cold <= 0) Double.NaN else chars / cold

    /** [reads] in words: "1.6k characters/s". */
    fun readsText(v: Double): String = if (v.isNaN()) "—" else if (v >= 1000) "${f(v / 1000)}k characters/s" else "${Math.round(v)} characters/s"

    fun prefixText(p: PrefixCheck): String {
        val k = "${Math.round(p.chars / 1000.0)}k characters"
        return "Repeated start (${p.model}, $k): first word ${f(p.cold)} s fresh (it reads ${readsText(reads(p.chars, p.cold))}), ${f(p.same)} s the same again, " +
            "${f(p.newEnd)} s with a new question: " +
            if (reuses(p)) "the Tiiny reuses what it has read, so long chats start sooner." else "the Tiiny reads everything again each time."
    }

    /** One pair's result from its raw measurements: what History keeps and the text shown after the test. */
    fun analyze(raw: SpeedRaw, at: Long, by: String = "phone"): SpeedResult {
        require(raw.runs.isNotEmpty()) { "no run finished" }
        val bigRates = raw.runs.map { it.bigAlone.rate }
        val smallRates = raw.runs.map { it.smallAlone.rate }
        val bothGains = raw.runs.map { r ->
            gain(r.bigAlone.tokens / r.bigAlone.rate + r.smallAlone.tokens / r.smallAlone.rate,
                maxOf(r.bigAlone.tokens / r.bigBoth.rate, r.smallAlone.tokens / r.smallBoth.rate))
        }
        val helperGains = raw.runs.map { r ->
            gain(2 * r.smallAlone.tokens / r.smallAlone.rate, maxOf(r.smallAlone.tokens / r.help1.rate, r.smallAlone.tokens / r.help2.rate))
        }
        val (bigOk, bigOut) = clean(bigRates, bigRates.average() * 0.1)
        val (smallOk, smallOut) = clean(smallRates, smallRates.average() * 0.1)
        val (bothOk, bothOut) = clean(bothGains, 5.0)
        val (helperOk, helperOut) = clean(helperGains, 5.0)
        val (smallJobOk, smallJobOut) = clean(raw.runs.map { it.smallJob }, 1.0)
        val (bigJobOk, bigJobOut) = clean(raw.runs.map { it.bigJob }, 1.0)
        val codeRates = raw.runs.mapNotNull { it.bigCode?.rate }
        val (codeOk, codeOut) = clean(codeRates, (codeRates.takeIf { it.isNotEmpty() }?.average() ?: 0.0) * 0.1)
        val codeRate = codeOk.takeIf { it.isNotEmpty() }?.average() ?: Double.NaN
        fun mid(l: List<Double>) = l.filter { !it.isNaN() }.takeIf { it.isNotEmpty() }?.let { median(it) } ?: Double.NaN
        val bigDecode = mid(raw.runs.map { it.bigAlone.decode })
        val codeDecode = mid(raw.runs.map { it.bigCode?.decode ?: Double.NaN })
        val bigRate = bigOk.average()
        val smallRate = smallOk.average()
        val smallJob = smallJobOk.average()
        val bigJob = bigJobOk.average()
        fun outText(out: List<Double>, show: (Double) -> String) =
            if (out.isEmpty()) "" else " [left out as outlier${if (out.size > 1) "s" else ""}: ${out.joinToString(", ") { show(it) }}]"
        fun spread(l: List<Double>, out: List<Double>) =
            (if (l.size > 1) " (${f(l.min())}–${f(l.max())})" else "") + outText(out) { f(it) }
        fun verdict(l: List<Double>, out: List<Double>) =
            verdictWord(l.average()) + (if (l.size > 1) ", runs ${l.joinToString(" / ") { pct(it) }}" else "") + outText(out) { pct(it) }
        val bigPrefix = raw.prefix.firstOrNull { it.model == raw.bigName }
        val smallPrefix = raw.prefix.firstOrNull { it.model == raw.smallName }
        val record = SpeedRecord(
            at, raw.bigName, raw.smallName, raw.runs.size, bigRate, smallRate, bothOk.average(), helperOk.average(),
            bigOut.size + smallOut.size + bothOut.size + helperOut.size + smallJobOut.size + bigJobOut.size + codeOut.size, smallJob, bigJob,
            bigPrefix?.cold ?: Double.NaN, bigPrefix?.same ?: Double.NaN, by, bigCodeRate = codeRate,
            bigDecode = bigDecode, bigCodeDecode = codeDecode,
            prefixChars = (bigPrefix ?: smallPrefix)?.chars ?: 0, smallPrefixCold = smallPrefix?.cold ?: Double.NaN,
        )
        val faster = (smallRate / bigRate - 1) * 100
        val pages = if (smallRate >= bigRate * PAGE_RULE)
            "${raw.smallName} is ${pct(faster)} faster than ${raw.bigName}: it condenses web pages."
        else
            "${raw.smallName} isn't at least 25% faster than ${raw.bigName} (${if (faster >= 0) "+" else ""}${if (faster in 24.5..25.0) "24.9%" else pct(faster)}): " +
                "${raw.bigName} reads web pages itself."
        val done = raw.runs.size
        val text = (if (done > 1) "Average of $done runs. " else "") +
            (if (raw.left > 0) "${raw.left} run${if (raw.left > 1) "s" else ""} left out after errors. " else "") +
            "Alone: ${raw.bigName} ${f(bigRate)} tok/s${spread(bigOk, bigOut)}, ${raw.smallName} ${f(smallRate)} tok/s${spread(smallOk, smallOut)}.\n" +
            (if (codeRate.isNaN()) "" else "${raw.bigName} writing code: ${f(codeRate)} tok/s${spread(codeOk, codeOut)}, " +
                "${f(codeRate / bigRate)}× its speed in a chat.\n") +
            (if (bigDecode.isNaN()) "" else "${raw.bigName}'s own timings (writing alone, without the wait for the first word): " +
                "${f(bigDecode)} tok/s" + (if (codeDecode.isNaN()) "" else ", code ${f(codeDecode)} tok/s") + ".\n") +
            "Both models at once: ${verdict(bothOk, bothOut)}.\n" +
            "${raw.smallName} twice at once: ${verdict(helperOk, helperOut)}.\n" +
            "A helper job (condensing a chat, thinking as the app asks): ${raw.smallName} ${f(smallJob)} s${spread(smallJobOk, smallJobOut)}, " +
            "${raw.bigName} ${f(bigJob)} s${spread(bigJobOk, bigJobOut)}.\n" +
            pages + raw.prefix.joinToString("") { "\n" + prefixText(it) }
        return SpeedResult(record, text, bigRate, smallRate)
    }

    /**
     * Models found about as quick at the helper job (within 15%) as the quickest measured recommended helper, and no
     * heavier on the NPU than the heaviest recommended one (+5 points). [jobs]: model name → average seconds;
     * [models]: (id, name, NPU share); [recIds]: the recommended helpers. Returns the ids that earn 👍 too.
     */
    fun measuredHelpers(jobs: Map<String, Double>, models: List<Triple<String, String, Double?>>, recIds: Set<String>): Set<String> {
        val recs = models.filter { it.first in recIds }
        val best = recs.mapNotNull { jobs[it.second] }.minOrNull() ?: return emptySet()
        val heaviest = recs.mapNotNull { it.third }.maxOrNull() ?: return emptySet()
        return models.filter { (id, name, npu) ->
            id !in recIds && (npu ?: 100.0) <= heaviest + 5 && (jobs[name] ?: Double.MAX_VALUE) <= best * 1.15
        }.map { it.first }.toSet()
    }

    // How the NAS agent hands back what it measured (the same fields the phone measures).
    fun took(o: JSONObject) = Took(o.optInt("tokens"), o.optDouble("secs"), o.optDouble("decode"))
    fun tookJson(t: Took): JSONObject = JSONObject().put("tokens", t.tokens).putNum("secs", t.secs)
        .apply { if (!t.decode.isNaN()) put("decode", t.decode) }

    fun rawJson(r: SpeedRaw): JSONObject = JSONObject()
        .put("big_id", r.bigId).put("big_name", r.bigName).put("small_id", r.smallId).put("small_name", r.smallName)
        .put("left", r.left)
        .put("runs", JSONArray(r.runs.map { run ->
            JSONObject().put("big_alone", tookJson(run.bigAlone)).put("small_alone", tookJson(run.smallAlone))
                .put("big_both", tookJson(run.bigBoth)).put("small_both", tookJson(run.smallBoth))
                .put("help1", tookJson(run.help1)).put("help2", tookJson(run.help2))
                .put("small_job", run.smallJob).put("big_job", run.bigJob)
                .apply { run.bigCode?.let { put("big_code", tookJson(it)) } }
        }))
        .put("prefix", JSONArray(r.prefix.map {
            JSONObject().put("model", it.model).put("chars", it.chars).put("cold", it.cold).put("same", it.same).put("new_end", it.newEnd)
        }))

    fun raw(o: JSONObject): SpeedRaw {
        val runs = o.optJSONArray("runs") ?: JSONArray()
        val pre = o.optJSONArray("prefix") ?: JSONArray()
        return SpeedRaw(
            o.optString("big_id"), o.optString("big_name"), o.optString("small_id"), o.optString("small_name"),
            (0 until runs.length()).mapNotNull { i ->
                runs.optJSONObject(i)?.let { x ->
                    SpeedRun(
                        took(x.getJSONObject("big_alone")), took(x.getJSONObject("small_alone")),
                        took(x.getJSONObject("big_both")), took(x.getJSONObject("small_both")),
                        took(x.getJSONObject("help1")), took(x.getJSONObject("help2")),
                        x.optDouble("small_job"), x.optDouble("big_job"),
                        x.optJSONObject("big_code")?.let { took(it) },
                    )
                }
            },
            o.optInt("left"),
            (0 until pre.length()).mapNotNull { i ->
                pre.optJSONObject(i)?.let { p -> PrefixCheck(p.optString("model"), p.optInt("chars"), p.optDouble("cold"), p.optDouble("same"), p.optDouble("new_end")) }
            },
        )
    }
}

/** The wait in chats by how much was sent: short, medium and long chats. */
object ChatWaits {
    /** (label, middle wait in seconds, how many) for each band with answers in it; [l]: (characters sent, seconds). */
    fun bands(l: List<Pair<Int, Double>>): List<Triple<String, Double, Int>> {
        val known = l.filter { it.first > 0 }
        return listOf(
            Triple("short chats", 0, 8_000),
            Triple("medium", 8_000, 32_000),
            Triple("long", 32_000, Int.MAX_VALUE),
        ).mapNotNull { (label, from, to) ->
            val w = known.filter { it.first in from until to }.map { it.second }
            if (w.isEmpty()) null else Triple(label, SpeedMath.median(w), w.size)
        }
    }

    /** From this many prompt tokens on, the share reused says something (shorter ones are re-read in a moment anyway). */
    const val REUSE_FROM = 1000

    /**
     * How much of the prompt the Tiiny reused (its own count, in every answer), over the answers with prompts of
     * [REUSE_FROM] tokens or more: (percent of all their prompt tokens, how many answers); null when none reported it.
     * [l]: (prompt tokens, reused tokens).
     */
    fun reuse(l: List<Pair<Int, Int>>): Pair<Double, Int>? {
        val long = l.filter { it.first >= REUSE_FROM }
        if (long.isEmpty()) return null
        val total = long.sumOf { it.first.toLong() }
        return 100.0 * long.sumOf { it.second.coerceIn(0, it.first).toLong() } / total to long.size
    }
}

/**
 * A pair (main + helper) over all its speed tests, for the statistics table: averages of what was measured, whether
 * the helper also condenses web pages (it does when it writes at least 25% faster than the main model alone), how
 * many tests, and the latest warning (NPU fault, hot).
 */
data class PairStats(
    val big: String, val small: String, val bigRate: Double, val smallRate: Double, val together: Double,
    val helperTwice: Double, val smallJob: Double, val bigJob: Double, val condenses: Boolean, val tests: Int,
    val note: String, val outliers: Boolean,
    /** The main model writing code (tok/s), over the tests that measured it; NaN: none did. */
    val bigCode: Double = Double.NaN,
    /** The main model's own writing speed (its timings), prose and code; NaN: it never sent them. */
    val bigDecode: Double = Double.NaN, val bigCodeDecode: Double = Double.NaN,
    /** When the pair was last tested (5.8.29: a new test only moved the averages, so it looked as if it were missing). */
    val last: Long = 0L,
) {
    /**
     * The wait for the first word (seconds) in a ~300-token answer: the time measured less the time the model says it
     * spent writing; what reading the prompt and the Tiiny's own start cost. NaN without the model's timings.
     */
    val firstWait: Double get() = firstWaitOf
    /** Per test with timings, then averaged (set by [of]); not from averages of different tests. */
    var firstWaitOf: Double = Double.NaN
        private set

    /**
     * How much faster the model writes code than prose, by its own figures: the speculative decoding's draft guesses
     * code better (Tiiny: about 6 tokens accepted per round for code, 2 to 3 for prose). NaN without both figures.
     */
    val draftGain: Double get() = draftGainOf
    var draftGainOf: Double = Double.NaN
        private set

    /**
     * The long prompt (5.8.101): the main model's first word after reading it fresh (seconds), and how fast the main
     * model and the helper read it (characters a second). Each per test, then averaged; NaN: not measured.
     */
    var longStart: Double = Double.NaN
        private set
    var bigReads: Double = Double.NaN
        private set
    var smallReads: Double = Double.NaN
        private set

    companion object {
        /** The answer length the speed test asks for (max_tokens). */
        const val FIRST_WAIT_TOKENS = 300.0

        private fun avg(v: List<Double>) = v.filter { !it.isNaN() }.takeIf { it.isNotEmpty() }?.average() ?: Double.NaN

        fun of(all: List<SpeedRecord>): List<PairStats> = all.groupBy { it.big to it.small }.map { (k, l) ->
            val big = avg(l.map { it.bigRate })
            val small = avg(l.map { it.smallRate })
            PairStats(
                k.first, k.second, big, small, avg(l.map { it.bothGain }), avg(l.map { it.helperGain }),
                avg(l.map { it.smallJob }), avg(l.map { it.bigJob }),
                !big.isNaN() && !small.isNaN() && small >= big * SpeedMath.PAGE_RULE, l.size,
                l.maxByOrNull { it.at }?.note.orEmpty(), l.any { it.outliers > 0 }, avg(l.map { it.bigCodeRate }),
                avg(l.map { it.bigDecode }), avg(l.map { it.bigCodeDecode }), l.maxOf { it.at },
            ).apply {
                // Each from one test's own figures, then averaged: the measured speed of a test without timings
                // mustn't be set against the timings of another (it gave "0.0 s" first words).
                firstWaitOf = avg(l.map { r ->
                    if (r.bigDecode.isNaN() || r.bigRate.isNaN() || r.bigRate <= 0) Double.NaN
                    else maxOf(0.0, FIRST_WAIT_TOKENS / r.bigRate - FIRST_WAIT_TOKENS / r.bigDecode)
                })
                draftGainOf = avg(l.map { r -> if (r.bigDecode.isNaN() || r.bigCodeDecode.isNaN() || r.bigDecode <= 0) Double.NaN else r.bigCodeDecode / r.bigDecode })
                longStart = avg(l.map { it.prefixCold })
                bigReads = avg(l.map { it.bigReads })
                smallReads = avg(l.map { it.smallReads })
            }
        }
    }
}

/** A model as measured in your chats: writing speed alone and beside another, the waits, how much was reused. */
data class ChatStats(
    val model: String, val alone: Double, val beside: Double, val firstWord: Double, val answerStarts: Double,
    val reused: Double, val answers: Int, val bands: String,
) {
    companion object {
        private fun med(v: List<Double>) = v.takeIf { it.isNotEmpty() }?.let { SpeedMath.median(it) } ?: Double.NaN

        fun of(chats: List<StudioViewModel.ChatSpeed>): List<ChatStats> = chats.groupBy { it.model }.map { (m, l) ->
            val rated = l.filter { !it.rate.isNaN() }
            val waited = l.filter { it.wait > 0 }
            ChatStats(
                m, med(rated.filter { it.alone }.map { it.rate }), med(rated.filter { !it.alone }.map { it.rate }),
                med(waited.map { it.wait }), med(waited.filter { it.answerWait > 0 }.map { it.answerWait }),
                ChatWaits.reuse(l.map { it.prompt to it.cached })?.first ?: Double.NaN, l.size,
                ChatWaits.bands(waited.map { it.chars to it.wait }).takeIf { it.size > 1 }
                    ?.joinToString(" · ") { (label, secs, _) -> "${label.substringBefore(' ')} ${SpeedMath.f(secs)} s" }.orEmpty(),
            )
        }
    }
}
