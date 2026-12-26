package app.tiinyremote

import org.json.JSONObject

/**
 * Helper or decision model for "how deeply to think" (Auto thinking)? The fast helper writes one word (LOW, MEDIUM,
 * HIGH); a d3 decision model (vllm-sr, via POST /v1/systemone) doesn't write at all: it reads the question once and
 * gives each option a probability. A chat model gets the question as quoted material to rate, not to answer (5.8.28).
 * This test asks each chosen model (chat or classification) the same 18 questions,
 * with the depth they should get, and ranks them: fitting beside the chat model (at most 9% of the NPU) first, then
 * right answers, time and size.
 */
object DecisionTest {
    /** (question, the depth it should get). */
    val QUESTIONS = listOf(
        "Hi, how are you today?" to "low",
        "What's the capital of Portugal?" to "low",
        "Danke für die Hilfe!" to "low",
        "How many centimetres are in a metre?" to "low",
        "Can you explain how a heat pump works?" to "medium",
        "Write a friendly email inviting my team to a barbecue on Friday." to "medium",
        "What are the main differences between a Roth IRA and a traditional IRA?" to "medium",
        "Erkläre mir kurz, was ein Zinseszins ist." to "medium",
        "Prove that the square root of 2 is irrational." to "high",
        "My Python function returns None instead of the sum of a list; here it is: def s(l):\n  t=0\n  for x in l: t+=x" to "high",
        "Plan a 5-day trip through Switzerland by train for a family of four on a budget of 3000 francs, with a day-by-day schedule." to "high",
        "A bat and a ball cost 1.10 together; the bat costs 1.00 more than the ball. What does the ball cost? Explain." to "high",
        // 5.8.27: six that don't give themselves away by their length or tone (d3 had all twelve right, so the test
        // no longer told the decision models apart).
        "ok thx 👍" to "low",
        "What day comes after Tuesday?" to "low",
        "Summarise the plot of Romeo and Juliet in three sentences." to "medium",
        "Wie schreibe ich eine höfliche Erinnerung an eine unbezahlte Rechnung?" to "medium",
        "Is 221 a prime number? Show why." to "high",
        "Hi! Quick one 🙂 if I put 500 francs a month into a fund at 4% a year, how much do I have after 15 years?" to "high",
    )

    private val CRITERIA = JSONObject()
        .put("low", "greetings, thanks, simple facts and small talk: answer straight away")
        .put("medium", "ordinary questions, explanations and everyday writing")
        .put("high", "maths, code, logic, analysis, comparisons, planning or anything tricky")

    /**
     * What d3 made of a question: the depth it picked, and how sure it was that the question is easy (Low). When it's
     * unsure (its first choice under 60%), it takes the deeper of its first two: a shallow answer costs more than a
     * little thinking too many.
     */
    data class Decision(val depth: String?, val easy: Double, val raw: String)

    /** d3's call for [q]. "Easy" (for the helper) is Low at [EASY] or more. */
    // 60 s (5.8.73; 30 before): Tiiny's pages give 20 to 60 s for an answer while an image or a video is made.
    fun decide(c: DeviceClient, model: String, q: String, timeoutSec: Int = 60): Decision {
        val body = JSONObject().put("model", model).put("state", "A user's message to a chat assistant:\n\n" + q.take(2000))
            .put("questions", JSONObject().put("depth", JSONObject().put("type", "choice")
                .put("instructions", "How much should a careful assistant think before answering this message?")
                .put("criteria", CRITERIA)))
        val r = c.request("POST", "/v1/systemone", body, timeoutSec, log = false)
        if (!r.ok) throw MediaException("${model.substringAfterLast('/')}: ${r.error()}")
        val a = r.json().optJSONObject("answers")?.optJSONObject("depth")
        val probs = LEVELS.associateWith { a?.optJSONObject("probabilities")?.optDouble(it) ?: Double.NaN }
        val pick = (a?.optString("choice")?.ifBlank { null } ?: a?.optString("answer")?.ifBlank { null })?.lowercase()
            ?.takeIf { it in LEVELS }
        return Decision(safer(pick, probs), probs["low"]?.takeIf { !it.isNaN() } ?: if (pick == "low") 1.0 else 0.0, r.text.take(300))
    }

    val LEVELS = listOf("low", "medium", "high")
    const val EASY = 0.75

    /** Unsure (first choice under 60%): the deeper of the first two. */
    internal fun safer(pick: String?, probs: Map<String, Double>): String? {
        val ranked = probs.filterValues { !it.isNaN() }.entries.sortedByDescending { it.value }
        if (pick == null || ranked.size < 2 || ranked[0].value >= 0.6) return pick
        val two = listOf(ranked[0].key, ranked[1].key)
        return two.maxBy { LEVELS.indexOf(it) }
    }

    /**
     * A short follow-up ("And why?", "Show the steps") says little by itself: with the user's message before it, the
     * decision model sees what it is about (5.8.27). Longer messages, and a chat's first, go as they are.
     */
    fun followUp(q: String, earlier: String?): String =
        if (earlier.isNullOrBlank() || q.trim().split(Regex("\\s+")).size > 8) q
        else "(A follow-up to the user's earlier message: \"${earlier.trim().replace(Regex("\\s+"), " ").take(300)}\")\n\n$q"

    /** The d3 model's pick for [q] (with the unsure rule) and the raw answer. */
    /** One log line when the decision model was asked and gave nothing in time (5.8.76: it was skipped without a word). */
    fun skipped(name: String, timeoutSec: Int, e: Throwable, next: String): String =
        "Thinking on Auto: $name gave no answer within $timeoutSec s (${(e.message ?: e.javaClass.simpleName).take(120)}); $next decides."

    fun d3(c: DeviceClient, model: String, q: String, timeoutSec: Int = 60): Pair<String?, String> =
        decide(c, model, q, timeoutSec).let { it.depth to it.raw }

    fun helper(c: DeviceClient, model: String, q: String, timeoutSec: Int = 30): String? = helperRaw(c, model, q, timeoutSec).first

    /** The depth a chat model gave [q] (null: no rating in its reply) and the reply itself. */
    fun helperRaw(c: DeviceClient, model: String, q: String, timeoutSec: Int = 30): Pair<String?, String> =
        // 16 tokens: room for "**Medium**" or "Low." (5 cut some models off before the word).
        Tools.chatOnce(c, model, DEPTH_SYSTEM, depthUser(q), 16, timeoutSec = timeoutSec).let { depthWord(it) to it }

    /**
     * The rating in a reply: exactly one of the three words, in a reply that is short or begins with it ("Low.",
     * "**Medium**", "Depth: HIGH"). The start of an answer to the question itself that happens to hold one of the
     * words ("The high point of…") is no rating (5.8.28: any reply with the word in it counted).
     */
    internal fun depthWord(reply: String): String? {
        val words = reply.uppercase().replace(Regex("[^A-Z]+"), " ").trim().split(' ').filter { it.isNotEmpty() }
        val found = words.filter { it == "LOW" || it == "MEDIUM" || it == "HIGH" }.distinct()
        if (found.size != 1) return null
        return if (words.size <= 6 || words.first() == found[0]) found[0].lowercase() else null
    }

    /** How this version asks chat models (in a record: 1 until 5.8.27, the bare question; 2 the quoted message). */
    const val METHOD = 2

    /** At most this share of the NPU (percent) for a decision model: it stays loaded beside the chat model. */
    const val NPU_LIMIT = 9.0

    /** How a model takes the test: a classification model picks an option (/v1/systemone), a chat model writes a word. */
    fun kindOf(m: ModelInfo) = if (m.isClassifier) "classify" else "chat"

    /** The models the test is for: chat models and classification models, by name. */
    fun candidates(models: List<ModelInfo>) = models.filter { it.isChat || it.isClassifier }.sortedBy { it.name.lowercase() }

    /** Fits beside the chat model: at most [NPU_LIMIT] of the NPU. */
    fun fits(npu: Double?) = npu != null && npu <= NPU_LIMIT

    /** One model on all the questions (it must be loaded). */
    fun measure(c: DeviceClient, m: ModelInfo, stop: () -> Boolean = { false }, show: (String) -> Unit): DecisionRecord {
        val kind = kindOf(m)
        var right = 0
        var failed = 0
        var answered = 0
        val secs = ArrayList<Double>()
        val easySent = ArrayList<Boolean>()
        var logged = false
        val misses = ArrayList<DecisionMiss>()
        for ((i, qa) in QUESTIONS.withIndex()) {
            if (stop()) throw MediaException("Stopped")
            show("${m.name}: question ${i + 1} of ${QUESTIONS.size}")
            val t0 = System.nanoTime()
            val got = try {
                if (kind == "classify") {
                    val d = decide(c, m.id, qa.first)
                    if (!logged) { logged = true; ApiLog.add("Decision test, ${m.name}: /v1/systemone answered: ${d.raw}", "Test") }
                    easySent += d.easy >= EASY
                    d.depth
                } else helperRaw(c, m.id, qa.first).let { (depth, reply) ->
                    // No rating in the reply: it began to answer the question itself (the first one is logged).
                    if (depth == null) { if (answered++ == 0) ApiLog.add("Decision test, ${m.name}: answered instead of rating: \"${reply.take(80)}\"", "Test") }
                    depth
                }
            } catch (e: Exception) {
                if (stop()) throw MediaException("Stopped")
                if (kind == "classify" && easySent.size <= i) easySent += false
                ApiLog.add("Decision test, ${m.name}: ${e.message}", "Test", isProblem = true)
                null
            }
            secs += (System.nanoTime() - t0) / 1e9
            if (got == null) failed++ else if (got == qa.second) right++
            if (got != qa.second) misses += DecisionMiss(qa.first, qa.second, got.orEmpty())
        }
        val easy = QUESTIONS.indices.filter { QUESTIONS[it].second == "low" }
        // A classification model is also asked the project-search set (5.8.116): 16 question-and-passage pairs.
        val pass = if (kind == "classify") PassageCheck.measure(c, m.id, stop) { i -> show("${m.name}: project search, pair ${i + 1} of ${PassageCheck.SET.size}") } else SetResult()
        // And the web-and-files set (5.8.116): 18 messages that need the web, the project's files, or neither.
        val route = if (kind == "classify") RouteCheck.measure(c, m.id, stop) { i -> show("${m.name}: web and files, message ${i + 1} of ${RouteCheck.SET.size}") } else SetResult()
        // The wording trial for that set (5.8.118, [RouteTrial]): three wordings, each measured by what the app would do.
        val trial = if (kind == "classify") RouteTrial.measure(c, m.id, stop) { k, n -> show("${m.name}: wording trial, request ${k + 1} of $n") } else null
        return DecisionRecord(
            System.currentTimeMillis(), m.id, m.name, kind, right, QUESTIONS.size, secs.sorted()[secs.size / 2], failed,
            m.npuUsage ?: Double.NaN,
            if (kind == "classify") easy.count { easySent.getOrElse(it) { false } } else -1,
            if (kind == "classify") QUESTIONS.indices.count { QUESTIONS[it].second != "low" && easySent.getOrElse(it) { false } } else -1,
            answered = answered, v = METHOD, misses = misses, passRight = pass.right, passAsked = pass.asked, passLost = pass.lost,
            routeRight = route.right, routeAsked = route.asked, routeLost = route.lost,
            passMisses = pass.misses.takeIf { pass.asked > 0 }, routeMisses = route.misses.takeIf { route.asked > 0 }, trial = trial,
        )
    }

    /** What the NAS agent needs to ask exactly as the app does. */
    fun spec(models: List<ModelInfo>): JSONObject = JSONObject()
        .put("models", org.json.JSONArray(models.map {
            JSONObject().put("id", it.id).put("name", it.name).put("kind", kindOf(it)).apply { it.npuUsage?.let { n -> put("npu", n) } }
        }))
        .put("questions", org.json.JSONArray(QUESTIONS.map { org.json.JSONArray(listOf(it.first, it.second)) }))
        .put("criteria", CRITERIA).put("depth_system", DEPTH_SYSTEM).put("easy", EASY)
        // The question as quoted material in the user message (agent 2.9.9), as the app asks from 5.8.28.
        .put("depth_user", DEPTH_USER).put("depth_slot", DEPTH_SLOT).put("method", METHOD)
        .put("instructions", "How much should a careful assistant think before answering this message?")
        .put("state_prefix", "A user's message to a chat assistant:\n\n")
        // The project-search set (agent 2.9.46): each pair's text as the app sends it, whether it helps, and where a passage goes.
        // From agent 2.9.47 each entry carries its short name too, for the list of missed ones.
        .put("passages", org.json.JSONArray(PassageCheck.SET.map { org.json.JSONArray(listOf(PassageCheck.state(it.question, it.passage), it.helps, it.label)) }))
        .put("passage_instructions", PassageCheck.INSTRUCTIONS).put("passage_goes_at", PassageCheck.GOES_AT)
        // The web-and-files set (agent 2.9.46): each message's text as the app sends it and what it needs.
        .put("routes", org.json.JSONArray(RouteCheck.SET.map { org.json.JSONArray(listOf(it.state, it.want, it.label)) }))
        // The wording trial (agent 2.9.48): requests the agent asks as they are; it hands the raw answers back.
        .put("probe", org.json.JSONArray(RouteTrial.probes().map { org.json.JSONArray(listOf(it.id, it.state, it.questions)) }))
        .put("route_instructions", RouteCheck.INSTRUCTIONS).put("route_criteria", RouteCheck.CRITERIA).put("route_leave_at", RouteCheck.LEAVE_AT)

    /** The ranking: fitting models first, then most right, fastest, smallest. */
    val RANK: Comparator<DecisionRecord> = compareBy<DecisionRecord> { if (fits(it.npu.takeIf { n -> !n.isNaN() })) 0 else 1 }
        // By share, not by count (5.8.27: results from the first 12 questions stand beside those from 18).
        .thenByDescending { it.right.toDouble() / maxOf(1, it.asked) }
        .thenBy { if (it.medianSec.isNaN()) Double.MAX_VALUE else it.medianSec }
        .thenBy { if (it.npu.isNaN()) Double.MAX_VALUE else it.npu }

    /** The missed questions of [list], model by model, for the log and to share; blank: none noted. */
    fun missed(list: List<DecisionRecord>): String = list.sortedWith(RANK).filter { it.missed().isNotBlank() }.joinToString("\n") { "${it.name}:\n${it.missed()}" }

    /** A finished batch in words, best first. */
    fun summary(list: List<DecisionRecord>): String = if (list.isEmpty()) "Decision test: no model answered." else
        list.sortedWith(RANK).let { l ->
            // The first line says the outcome (the NAS's report shows only it), then each model ranked.
            "Decision test of ${count(l.size, "model")}: best ${l[0].line()}\n" +
                l.mapIndexed { i, r -> "${i + 1}. ${r.line()}" }.joinToString("\n")
        }
}

/** A question a model got wrong: the depth it should get and the one it gave (blank: no rating). */
data class DecisionMiss(val question: String, val want: String, val got: String) {
    fun line() = question.replace(Regex("\\s+"), " ").let { if (it.length > 90) it.take(89) + "…" else it } + " → " + cap(want) + " expected, " +
        if (got.isBlank()) "no rating given" else cap(got) + " given"

    private fun cap(s: String) = s.replaceFirstChar { it.uppercase() }
}

/**
 * One model's decision test: right answers of [asked], the median seconds per question, its NPU share, and for a
 * classification model how many of the easy questions it would send to the helper ([easySent] of the easy third) and how many
 * harder ones too ([wrongSent], the mistake that counts); -1 for chat models.
 */
data class DecisionRecord(
    val at: Long, val id: String, val name: String, val kind: String, val right: Int, val asked: Int,
    val medianSec: Double, val failed: Int, val npu: Double, val easySent: Int = -1, val wrongSent: Int = -1,
    val by: String = "phone",
    /** Chat models: how often the reply held no rating (the model began to answer the question itself); part of [failed]. */
    val answered: Int = 0,
    /** How it was asked ([DecisionTest.METHOD]): results of another way stand apart, they don't compare. */
    val v: Int = 1,
    /** How long the model's test took, loading included (seconds; NaN before 5.8.88): what the estimates rest on. */
    val took: Double = Double.NaN,
    /** The questions it got wrong (5.8.103, on the NAS from agent 2.9.41); null: not noted. */
    val misses: List<DecisionMiss>? = null,
    /**
     * The project-search set (5.8.116, [PassageCheck]; classification models, on the NAS from agent 2.9.46): right of
     * [passAsked], and helpful passages called no ([passLost]). [passAsked] 0: not asked.
     */
    val passRight: Int = 0, val passAsked: Int = 0, val passLost: Int = 0,
    /**
     * The web-and-files set (5.8.116, [RouteCheck]; as above): first choices right of [routeAsked], and needed
     * searches the app would leave out ([routeLost]). [routeAsked] 0: not asked.
     */
    val routeRight: Int = 0, val routeAsked: Int = 0, val routeLost: Int = 0,
    /** The missed ones of the two sets in words (5.8.117, on the NAS from agent 2.9.47); null: not noted. */
    val passMisses: List<String>? = null, val routeMisses: List<String>? = null,
    /** The wording trial for the web-and-files set in words (5.8.118, [RouteTrial]; on the NAS from agent 2.9.48); null: not run. */
    val trial: List<String>? = null,
) {
    val current get() = v >= DecisionTest.METHOD || kind == "classify"

    val fits get() = DecisionTest.fits(npu.takeIf { !it.isNaN() })

    fun line() = "$name: $right of $asked right, " + (if (medianSec.isNaN()) "" else "${SpeedMath.f(medianSec)} s per question, ") +
        (if (npu.isNaN()) "NPU ?" else "${Math.round(npu)}% of the NPU") +
        (if (!fits) " (too big for a decision model)" else "") +
        (if (answered > 0) ", answered the question instead of rating it: $answered" else "") +
        (if (failed - answered > 0) ", ${failed - answered} without an answer" else "") +
        (if (easySent >= 0) "; easy ones to the helper: $easySent of ${asked / 3}" + (if (wrongSent > 0) ", $wrongSent harder too" else "") else "") +
        // The project-search set (5.8.116): what the switch under the test goes by.
        (if (passAsked > 0) "; project search: $passRight of $passAsked right, $passLost helpful called no" +
            (if (PassageCheck.passed(passRight, passAsked, passLost)) " (passed)" else " (not passed)") else "") +
        if (routeAsked > 0) "; web and files: $routeRight of $routeAsked right, $routeLost needed left out" +
            (if (RouteCheck.passed(routeRight, routeAsked, routeLost)) " (passed)" else " (not passed)") else ""

    /** Its missed questions, one a line; blank: none, or not noted. */
    fun missed(): String = listOf(
        (misses.orEmpty().map { it.line() } + passMisses.orEmpty().map { "Project search: $it" } + routeMisses.orEmpty().map { "Web and files: $it" }).joinToString("\n") { "• $it" },
        if (trial.isNullOrEmpty()) "" else "Wording trial for web and files:\n" + trial.joinToString("\n"),
    ).filter { it.isNotBlank() }.joinToString("\n")

    fun json(): JSONObject = JSONObject().put("at", at).put("id", id).put("name", name).put("kind", kind).put("right", right)
        .put("asked", asked).put("failed", failed).put("easy", easySent).put("wrong", wrongSent).put("by", by).put("answered", answered).put("v", v)
        .apply { if (!medianSec.isNaN()) put("median", medianSec); if (!npu.isNaN()) put("npu", npu) }.putNum("took", took)
        .apply { misses?.let { l -> put("misses", org.json.JSONArray(l.map { org.json.JSONArray(listOf(it.question, it.want, it.got)) })) } }
        .apply { if (passAsked > 0) put("p_right", passRight).put("p_asked", passAsked).put("p_lost", passLost) }
        .apply { if (routeAsked > 0) put("r_right", routeRight).put("r_asked", routeAsked).put("r_lost", routeLost) }
        .apply { passMisses?.let { put("p_misses", org.json.JSONArray(it)) }; routeMisses?.let { put("r_misses", org.json.JSONArray(it)) } }
        .apply { trial?.let { put("trial", org.json.JSONArray(it)) } }

    companion object {
        fun from(o: JSONObject) = DecisionRecord(
            o.optLong("at"), o.optString("id"), o.optString("name"), o.optString("kind", "chat"), o.optInt("right"),
            o.optInt("asked", DecisionTest.QUESTIONS.size), o.optDouble("median"), o.optInt("failed"), o.optDouble("npu"),
            o.optInt("easy", -1), o.optInt("wrong", -1), o.optString("by", "phone"), o.optInt("answered", 0), o.optInt("v", 1), o.optDouble("took"),
            o.optJSONArray("misses")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONArray(it) }.map { DecisionMiss(it.optString(0), it.optString(1), it.optString(2)) } },
            o.optInt("p_right", 0), o.optInt("p_asked", 0), o.optInt("p_lost", 0),
            o.optInt("r_right", 0), o.optInt("r_asked", 0), o.optInt("r_lost", 0),
            o.optJSONArray("p_misses")?.let { a -> (0 until a.length()).map { a.optString(it) } },
            o.optJSONArray("r_misses")?.let { a -> (0 until a.length()).map { a.optString(it) } },
            // Kept in words; from the NAS it comes as the raw answers by request, judged here.
            o.optJSONArray("trial")?.let { a -> (0 until a.length()).map { a.optString(it) } }
                ?: o.optJSONObject("probe")?.let { p -> RouteTrial.lines { id -> p.optJSONObject(id) } },
        )
    }
}
