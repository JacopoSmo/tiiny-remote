package app.tiinyremote

import org.json.JSONObject

/**
 * Helper or decision model for "how deeply to think" (Auto thinking)? The fast helper writes one word (LOW, MEDIUM,
 * HIGH); a d3 decision model (vllm-sr, via POST /v1/systemone) doesn't write at all: it reads the question once and
 * gives each option a probability. This test asks both the same 12 questions, with the depth they should get, and
 * compares right answers and time. The app only switches to d3 if it's clearly faster and at least as right.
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

    /** The d3 model's pick for [q] (with the unsure rule) and the raw answer. */
    fun d3(c: DeviceClient, model: String, q: String, timeoutSec: Int = 30): Pair<String?, String> =
        decide(c, model, q, timeoutSec).let { it.depth to it.raw }

    fun helper(c: DeviceClient, model: String, q: String, timeoutSec: Int = 30): String? =
        Tools.chatOnce(c, model, DEPTH_SYSTEM, q.take(2000), 5, timeoutSec = timeoutSec).uppercase().let { a ->
            when {
                "HIGH" in a -> "high"
                "MEDIUM" in a -> "medium"
                "LOW" in a -> "low"
                else -> null
            }
        }

    data class Result(val name: String, val right: Int, val asked: Int, val medianSec: Double, val failed: Int, val routing: String = "")

    /** Runs both on every question; [show] gets the progress. Both models must be loaded. */
    fun run(c: DeviceClient, helperId: String, d3Id: String, show: (String) -> Unit): Pair<Result, Result> {
        fun measure(name: String, ask: (String) -> String?): Result {
            var right = 0
            var failed = 0
            val secs = ArrayList<Double>()
            for ((i, qa) in QUESTIONS.withIndex()) {
                show("$name: question ${i + 1} of ${QUESTIONS.size}")
                val t0 = System.nanoTime()
                val got = try {
                    ask(qa.first)
                } catch (e: Exception) {
                    ApiLog.add("Decision test, $name: ${e.message}", "Chat", isProblem = true)
                    null
                }
                secs += (System.nanoTime() - t0) / 1e9
                if (got == null) failed++ else if (got == qa.second) right++
            }
            return Result(name, right, QUESTIONS.size, secs.sorted()[secs.size / 2], failed)
        }
        var logged = false
        val easySent = ArrayList<Boolean>()
        val d = measure(d3Id.substringAfterLast('/')) { q ->
            // A failed call counts as "not sent": the list stays in step with the questions.
            val dec = try { decide(c, d3Id, q) } catch (e: Exception) { easySent += false; throw e }
            if (!logged) { logged = true; ApiLog.add("Decision test: /v1/systemone answered: ${dec.raw}", "Chat") }
            easySent += dec.easy >= EASY
            dec.depth
        }.let { r ->
            // Easy questions to the helper: which would have gone there. Sending a harder one is the mistake that counts.
            val easy = QUESTIONS.indices.filter { QUESTIONS[it].second == "low" }
            val sent = easy.count { easySent.getOrElse(it) { false } }
            val wrong = QUESTIONS.indices.count { QUESTIONS[it].second != "low" && easySent.getOrElse(it) { false } }
            r.copy(routing = "Easy questions to the helper: $sent of ${easy.size} easy ones would go there, " +
                (if (wrong == 0) "no harder one" else "$wrong harder one${if (wrong > 1) "s" else ""} too (that would be a mistake)"))
        }
        val h = measure(helperId.substringAfterLast('/') + " (helper)") { q -> helper(c, helperId, q) }
        return h to d
    }

    /** The verdict in words: d3 only "clearly better" when at least as right and at least 30% faster. */
    fun verdict(h: Result, d: Result): String {
        fun line(r: Result) = "${r.name}: ${r.right} of ${r.asked} right, ${SpeedMath.f(r.medianSec)} s per question" +
            if (r.failed > 0) ", ${r.failed} without an answer" else ""
        val better = d.failed == 0 && d.right >= h.right && d.medianSec <= h.medianSec * 0.7
        return "Decision test (Auto thinking: Low, Medium or High per question):\n" + line(h) + "\n" + line(d) + "\n" +
            (if (better) "The decision model is clearly better here: faster and at least as right."
            else "The helper stays: the decision model isn't clearly faster and at least as right.") +
            if (d.routing.isNotBlank()) "\n" + d.routing + "." else ""
    }
}
