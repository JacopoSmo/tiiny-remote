package app.tiinyremote

import org.json.JSONObject

/**
 * The decision model's third job (5.8.116, the second of its further uses): before the chat model starts, it says
 * what a message needs: the web, the project's files, or nothing (a pick-one question on POST /v1/systemone, answered
 * with a likelihood for each). Decided 26 Dec 2026: one question for both; a fixed set of 30 messages the model must
 * pass first (27 right, at most one needed search left out); a search is left out only when its likelihood is 25% or
 * less; the web, once a message of a chat needed it, stays on for that chat (the web paragraph stands at the start
 * of the request, and a start that changes makes the Tiiny read the whole chat again). Any failure: as without it.
 */
object RouteCheck {
    /** A search is left out when the model gives it at most this (as [PassageCheck.GOES_AT]). */
    const val LEAVE_AT = 0.25
    const val PASS_RIGHT = 27
    const val PASS_LOST = 1
    const val WEB = "web"
    const val FILES = "files"
    const val NOTHING = "nothing"
    val ROUTES = listOf(WEB, FILES, NOTHING)
    const val INSTRUCTIONS = "What does the assistant need to answer this message well?"
    const val STATE_PREFIX = "A user's message to a chat assistant:\n\n"
    /**
     * The three answers, each described by the message alone (5.8.119). Told that a message stands in a project's
     * chat, d3-lite still judged it by itself and called "When does the contract end?" general knowledge (26 Dec
     * 2026: all six files messages missed). A trial of three wordings in one run (5.8.118) found this one: all 12
     * needed searches kept, none of 16 needless ones made.
     */
    val CRITERIA: JSONObject get() = JSONObject()
        .put(WEB, "asks for current or recent information, or something to look up online: news, weather, prices, results, opening hours, a web page")
        .put(FILES, "asks for a particular fact that only a specific document, contract, meeting, manual or project can tell: a date, an amount, a name, a decision, a value, or a summary of such a document")
        .put(NOTHING, "a remark on the conversation or a request to change the last answer (thanks, shorter, translate or rewrite it), small talk, or general knowledge, maths or code that needs no document")

    /** What the decision model reads (a short follow-up with the message before it, as for the depth). */
    fun state(message: String, earlier: String? = null) = STATE_PREFIX + DecisionTest.followUp(message.trim(), earlier).take(2000)

    /** One message of the set: its text, the message before it for a short follow-up, whether it stands in a project's chat (for its name), and what it needs. */
    class Case(val text: String, val want: String, val project: Boolean = false, val earlier: String? = null) {
        val state get() = state(text, earlier)
        /** The message in a list of missed ones. */
        val label get() = (if (project) "(project) " else "") + oneLine(text, 80) + (earlier?.let { " (after: ${oneLine(it, 40)})" } ?: "")
    }

    /**
     * The set, fixed so results compare: ten messages that need the web, ten the files, ten neither; English and
     * German. The files ones are worded as in a project's chat: they don't name the files. The first 18 are those
     * the wording was found with; the last 12 were written on 26 Dec 2026 before any model had seen them, so a pass
     * isn't the wording fitted to its own set.
     */
    val SET = listOf(
        Case("Will it rain in Bern tomorrow?", WEB),
        Case("What's the latest news on the rail strike?", WEB),
        Case("Wie viel kostet das neue Fairphone im Moment?", WEB),
        Case("Who won yesterday's match between Basel and Young Boys?", WEB),
        Case("Fasse mir diese Seite zusammen: https://www.admin.ch/gov/de/start.html", WEB),
        Case("Is the Gotthard road tunnel open right now?", WEB, project = true),
        Case("When does the contract end?", FILES, project = true),
        Case("Wie hoch ist die Kaution?", FILES, project = true),
        Case("Who approved the budget for the second phase?", FILES, project = true),
        Case("Which torque do the wheel bolts need?", FILES, project = true),
        Case("And for the second phase?", FILES, project = true, earlier = "Who approved the budget of the first phase?"),
        Case("Fasse das Protokoll der letzten Sitzung zusammen.", FILES, project = true),
        Case("Thanks, that helps!", NOTHING, project = true),
        Case("Shorter please.", NOTHING, project = true, earlier = "When does the contract end?"),
        Case("Übersetze deine Antwort ins Englische.", NOTHING, project = true),
        Case("Explain how a heat pump works.", NOTHING),
        Case("What is 17% of 2,350?", NOTHING),
        Case("Write a Python function that reverses a string.", NOTHING),
        // The twelve fresh ones.
        Case("What time does the Migros at Zurich main station close today?", WEB),
        Case("Wie ist der aktuelle Kurs von Euro zu Franken?", WEB),
        Case("What are today's headlines about the federal budget?", WEB),
        Case("Gibt es heute Stau auf der A1 Richtung Bern?", WEB, project = true),
        Case("What is the warranty period?", FILES, project = true),
        Case("Wer ist als Ansprechperson genannt?", FILES, project = true),
        Case("List the action items from the meeting.", FILES, project = true),
        Case("Welche Zahlungsfrist steht in der Offerte?", FILES, project = true),
        Case("Can you put that in a table?", NOTHING, project = true, earlier = "List the action items from the meeting."),
        Case("Mach es bitte etwas förmlicher.", NOTHING, project = true),
        Case("Why is the sky blue?", NOTHING),
        Case("Wie viele Tage hat ein Schaltjahr?", NOTHING),
    )

    /** What a message gets: [web] and [files] say whether that search stays; [said] is the model's answer in words. */
    class Route(val web: Boolean, val files: Boolean, val said: String)

    /** As without the check: both searches stay. */
    val ALL = Route(web = true, files = true, said = "")

    /** The model's first choice (null: no answer). */
    fun first(p: Map<String, Double>?): String? = p?.maxByOrNull { it.value }?.key

    /** Would the app leave [route] out? Only at a likelihood of [LEAVE_AT] or less; never without an answer. */
    fun leftOut(p: Map<String, Double>?, route: String): Boolean = p?.get(route)?.let { it <= LEAVE_AT } ?: false

    fun route(p: Map<String, Double>?): Route = if (p == null) ALL else Route(!leftOut(p, WEB), !leftOut(p, FILES),
        ROUTES.filter { it in p }.joinToString { "$it ${Math.round(p.getValue(it) * 100)}%" })

    fun passed(right: Int, asked: Int, lost: Int): Boolean = asked >= SET.size && right >= PASS_RIGHT && lost in 0..PASS_LOST

    /** Why the switch can't be on, for a decision model's newest result; null: it passed. */
    fun whyNot(r: DecisionRecord?): String? = when {
        r == null || r.routeAsked <= 0 -> "The decision model hasn't been asked the web-and-files set yet: run the Decision test first."
        // The set grew and its wording changed (5.8.119): a result of the 18 messages of before says nothing about this one.
        r.routeAsked < SET.size -> "The web-and-files set has changed since ${r.name} was asked: run the Decision test again."
        !passed(r.routeRight, r.routeAsked, r.routeLost) -> "${r.name} didn't pass the web-and-files set (${r.routeRight} of ${r.routeAsked} right, ${r.routeLost} needed left out; it needs $PASS_RIGHT and at most $PASS_LOST)."
        else -> null
    }

    /** The likelihood of each route for [stateText], or null when the model gave none. */
    fun ask(c: DeviceClient, model: String, stateText: String, timeoutSec: Int = 60, raw: (String) -> Unit = {}): Map<String, Double>? {
        val body = JSONObject().put("model", model).put("state", stateText)
            .put("questions", JSONObject().put("needs", JSONObject().put("type", "choice").put("instructions", INSTRUCTIONS).put("criteria", CRITERIA)))
        val r = c.request("POST", "/v1/systemone", body, timeoutSec, log = false)
        if (!r.ok) throw MediaException("${model.substringAfterLast('/')}: ${r.error()}")
        raw(r.text.take(300))
        return probs(r.json().optJSONObject("answers")?.optJSONObject("needs"))
    }

    /** The answer's likelihoods; one with only a choice counts as sure of it. */
    internal fun probs(a: JSONObject?): Map<String, Double>? {
        val p = ROUTES.mapNotNull { k -> a?.optJSONObject("probabilities")?.optDouble(k)?.takeIf { !it.isNaN() }?.let { k to it } }.toMap()
        if (p.isNotEmpty()) return p
        val pick = (a?.optString("choice")?.ifBlank { null } ?: a?.optString("answer")?.ifBlank { null })?.lowercase()?.takeIf { it in ROUTES } ?: return null
        return ROUTES.associateWith { if (it == pick) 1.0 else 0.0 }
    }

    /**
     * A missed message in words (5.8.117; the NAS agent writes the same line): what was expected, the model's
     * likelihoods, and whether the app would have left the needed search out.
     */
    fun missLine(label: String, want: String, p: Map<String, Double>?): String =
        "$label → $want expected; " + (if (p == null) "no answer" else route(p).said) + if (judge(p, want).second) "; the search would be left out" else ""

    /** One answer judged: is the first choice the wanted one, and would the app leave out the search the message needs? */
    internal fun judge(p: Map<String, Double>?, want: String): Pair<Boolean, Boolean> =
        (p != null && first(p) == want) to (want != NOTHING && leftOut(p, want))

    /** The set asked of one loaded classification model: right answers, and needed searches the app would leave out. */
    fun measure(c: DeviceClient, model: String, stop: () -> Boolean = { false }, show: (Int) -> Unit = {}): SetResult {
        var right = 0
        var lost = 0
        var failed = false
        val misses = ArrayList<String>()
        for ((i, case) in SET.withIndex()) {
            if (stop()) throw MediaException("Stopped")
            show(i)
            // The first answer and the first failure go to the log, so a result can be traced.
            val p = try {
                ask(c, model, case.state) { if (i == 0) ApiLog.add("Decision test, web and files: /v1/systemone answered: $it", "Test") }
            } catch (e: Exception) {
                if (stop()) throw MediaException("Stopped")
                if (!failed) { failed = true; ApiLog.add("Decision test, web and files: ${e.message}", "Test", isProblem = true) }
                null
            }
            val (r, l) = judge(p, case.want)
            if (r) right++
            if (l) lost++
            if (!r || l) misses += missLine(case.label, case.want, p)
        }
        return SetResult(right, SET.size, lost, misses)
    }

    /** What [message] needs by [decider] (loaded, passed the set), within 5 s; on any failure both searches stay. */
    fun decide(c: DeviceClient, decider: ModelInfo, message: String, earlier: String?): Route = try {
        route(ask(c, decider.id, state(message, earlier), timeoutSec = 5))
    } catch (e: Exception) {
        ApiLog.add("Web and files only when needed: ${decider.name} gave no answer in time (${(e.message ?: e.javaClass.simpleName).take(120)}); as without it", "Chat")
        ALL
    }
}
