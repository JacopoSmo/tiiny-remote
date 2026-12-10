package app.tiinyremote

import org.json.JSONObject

/**
 * Helper or decision model for "how deeply to think" (Auto thinking)? The fast helper writes one word (LOW, MEDIUM,
 * HIGH); a d3 decision model (vllm-sr, via POST /v1/systemone) doesn't write at all: it reads the question once and
 * gives each option a probability. This test asks each chosen model (chat or classification) the same 18 questions,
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
    fun decide(c: DeviceClient, model: String, q: String, timeoutSec: Int = 30): Decision {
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
    fun d3(c: DeviceClient, model: String, q: String, timeoutSec: Int = 30): Pair<String?, String> =
        decide(c, model, q, timeoutSec).let { it.depth to it.raw }

    fun helper(c: DeviceClient, model: String, q: String, timeoutSec: Int = 30): String? =
        // 16 tokens: room for "**Medium**" or "Low." (5 cut some models off before the word).
        Tools.chatOnce(c, model, DEPTH_SYSTEM, q.take(2000), 16, timeoutSec = timeoutSec).uppercase().let { a ->
            when {
                "HIGH" in a -> "high"
                "MEDIUM" in a -> "medium"
                "LOW" in a -> "low"
                else -> null
            }
        }

    /** At most this share of the NPU (percent) for a decision model: it stays loaded beside the chat model. */
    const val NPU_LIMIT = 9.0

    /** How a model takes the test: a classification model picks an option (/v1/systemone), a chat model writes a word. */
    fun kindOf(m: ModelInfo) = if (m.isClassifier) "classify" else "chat"

    /** The models the test is for: chat models and classification models, by name. */
    fun candidates(models: List<ModelInfo>) = models.filter { it.isChat || it.isClassifier }.sortedBy { it.name.lowercase() }

    /** Fits beside the chat model: at most [NPU_LIMIT] of the NPU. */
    fun fits(npu: Double?) = npu != null && npu <= NPU_LIMIT

    /** One model on all the questions (it must be loaded). */
    fun measure(c: DeviceClient, m: ModelInfo, show: (String) -> Unit): DecisionRecord {
        val kind = kindOf(m)
        var right = 0
        var failed = 0
        val secs = ArrayList<Double>()
        val easySent = ArrayList<Boolean>()
        var logged = false
        for ((i, qa) in QUESTIONS.withIndex()) {
            show("${m.name}: question ${i + 1} of ${QUESTIONS.size}")
            val t0 = System.nanoTime()
            val got = try {
                if (kind == "classify") {
                    val d = decide(c, m.id, qa.first)
                    if (!logged) { logged = true; ApiLog.add("Decision test, ${m.name}: /v1/systemone answered: ${d.raw}", "Test") }
                    easySent += d.easy >= EASY
                    d.depth
                } else helper(c, m.id, qa.first)
            } catch (e: Exception) {
                if (kind == "classify" && easySent.size <= i) easySent += false
                ApiLog.add("Decision test, ${m.name}: ${e.message}", "Test", isProblem = true)
                null
            }
            secs += (System.nanoTime() - t0) / 1e9
            if (got == null) failed++ else if (got == qa.second) right++
        }
        val easy = QUESTIONS.indices.filter { QUESTIONS[it].second == "low" }
        return DecisionRecord(
            System.currentTimeMillis(), m.id, m.name, kind, right, QUESTIONS.size, secs.sorted()[secs.size / 2], failed,
            m.npuUsage ?: Double.NaN,
            if (kind == "classify") easy.count { easySent.getOrElse(it) { false } } else -1,
            if (kind == "classify") QUESTIONS.indices.count { QUESTIONS[it].second != "low" && easySent.getOrElse(it) { false } } else -1,
        )
    }

    /** What the NAS agent needs to ask exactly as the app does. */
    fun spec(models: List<ModelInfo>): JSONObject = JSONObject()
        .put("models", org.json.JSONArray(models.map {
            JSONObject().put("id", it.id).put("name", it.name).put("kind", kindOf(it)).apply { it.npuUsage?.let { n -> put("npu", n) } }
        }))
        .put("questions", org.json.JSONArray(QUESTIONS.map { org.json.JSONArray(listOf(it.first, it.second)) }))
        .put("criteria", CRITERIA).put("depth_system", DEPTH_SYSTEM).put("easy", EASY)
        .put("instructions", "How much should a careful assistant think before answering this message?")
        .put("state_prefix", "A user's message to a chat assistant:\n\n")

    /** The ranking: fitting models first, then most right, fastest, smallest. */
    val RANK: Comparator<DecisionRecord> = compareBy<DecisionRecord> { if (fits(it.npu.takeIf { n -> !n.isNaN() })) 0 else 1 }
        // By share, not by count (5.8.27: results from the first 12 questions stand beside those from 18).
        .thenByDescending { it.right.toDouble() / maxOf(1, it.asked) }
        .thenBy { if (it.medianSec.isNaN()) Double.MAX_VALUE else it.medianSec }
        .thenBy { if (it.npu.isNaN()) Double.MAX_VALUE else it.npu }

    /** A finished batch in words, best first. */
    fun summary(list: List<DecisionRecord>): String = if (list.isEmpty()) "Decision test: no model answered." else
        list.sortedWith(RANK).let { l ->
            // The first line says the outcome (the NAS's report shows only it), then each model ranked.
            "Decision test of ${l.size} model${if (l.size != 1) "s" else ""}: best ${l[0].line()}\n" +
                l.mapIndexed { i, r -> "${i + 1}. ${r.line()}" }.joinToString("\n")
        }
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
) {
    val fits get() = DecisionTest.fits(npu.takeIf { !it.isNaN() })

    fun line() = "$name: $right of $asked right, " + (if (medianSec.isNaN()) "" else "${SpeedMath.f(medianSec)} s per question, ") +
        (if (npu.isNaN()) "NPU ?" else "${Math.round(npu)}% of the NPU") +
        (if (!fits) " (too big to keep loaded)" else "") + (if (failed > 0) ", $failed without an answer" else "") +
        if (easySent >= 0) "; easy ones to the helper: $easySent of ${asked / 3}" + (if (wrongSent > 0) ", $wrongSent harder too" else "") else ""

    fun json(): JSONObject = JSONObject().put("at", at).put("id", id).put("name", name).put("kind", kind).put("right", right)
        .put("asked", asked).put("failed", failed).put("easy", easySent).put("wrong", wrongSent).put("by", by)
        .apply { if (!medianSec.isNaN()) put("median", medianSec); if (!npu.isNaN()) put("npu", npu) }

    companion object {
        fun from(o: JSONObject) = DecisionRecord(
            o.optLong("at"), o.optString("id"), o.optString("name"), o.optString("kind", "chat"), o.optInt("right"),
            o.optInt("asked", DecisionTest.QUESTIONS.size), o.optDouble("median"), o.optInt("failed"), o.optDouble("npu"),
            o.optInt("easy", -1), o.optInt("wrong", -1), o.optString("by", "phone"),
        )
    }
}
