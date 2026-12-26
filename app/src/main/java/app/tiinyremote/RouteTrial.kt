package app.tiinyremote

import org.json.JSONObject

/**
 * A trial, to go once it has answered (5.8.118): the web-and-files set in three wordings, asked in the same Decision
 * test run. On 26 Dec 2026 d3-lite missed all six files messages of [RouteCheck.SET]: it judged each message by
 * itself ("When does the contract end?" got nothing 73%, files 5%), and the line saying it stands in a project's
 * chat didn't move it. Rather than guess a wording and publish, one run measures three, each by what the app would
 * do with its answers: how many of the 12 needed searches are kept, and how many of the 16 possible needless ones
 * are made (the web can be searched needlessly for 12 messages, a project's files for 4).
 *
 * The NAS agent (2.9.48) only asks the [probes] and hands the raw answers back; the judging is here alone.
 */
object RouteTrial {
    /** Wording 2: the three answers described by the message alone, without a word on where it was written. */
    val CRITERIA_2: JSONObject get() = JSONObject()
        .put(RouteCheck.WEB, "asks for current or recent information, or something to look up online: news, weather, prices, results, opening hours, a web page")
        .put(RouteCheck.FILES, "asks for a particular fact that only a specific document, contract, meeting, manual or project can tell: a date, an amount, a name, a decision, a value, or a summary of such a document")
        .put(RouteCheck.NOTHING, "a remark on the conversation or a request to change the last answer (thanks, shorter, translate or rewrite it), small talk, or general knowledge, maths or code that needs no document")
    /** Wording 3: two plain yes-or-no questions; a project's files are searched unless the message is clearly only a remark. */
    const val WEB_Q = "Does answering this message need current or recent information from the internet: news, weather, prices, results, opening hours or a web page?"
    const val REMARK_Q = "Is this message only a remark on the conversation or a request to change the previous answer (thanks, shorter, translate it, rewrite it), and not a new question about facts?"
    /** Wording 3: the files are left out only when "only a remark" is at least this likely. */
    const val REMARK_AT = 0.75
    val NAMES = listOf("as today", "the answers described by the message alone", "two yes-or-no questions")
    const val NEEDED = 12
    const val NEEDLESS = 16

    class Probe(val id: String, val state: String, val questions: JSONObject)

    private fun choice(criteria: JSONObject) = JSONObject().put("needs", JSONObject().put("type", "choice").put("instructions", RouteCheck.INSTRUCTIONS).put("criteria", criteria))
    private fun yesNo(key: String, q: String) = JSONObject().put(key, JSONObject().put("type", "noul").put("instructions", q))

    /** Every request of the trial: 18 for each of the first two wordings; for the third 18 on the web and 10 on the remark. */
    fun probes(): List<Probe> = RouteCheck.SET.flatMapIndexed { i, case ->
        val plain = RouteCheck.state(case.text, case.earlier, project = false)
        listOfNotNull(
            Probe("1:$i", case.state, choice(RouteCheck.CRITERIA)),
            Probe("2:$i", plain, choice(CRITERIA_2)),
            Probe("3w:$i", plain, yesNo("web", WEB_Q)),
            if (case.project) Probe("3r:$i", plain, yesNo("remark", REMARK_Q)) else null,
        )
    }

    private fun yes(a: JSONObject?, key: String): Double? = a?.optJSONObject(key)?.optDouble("noul")?.takeIf { !it.isNaN() }
    private fun pct(v: Double?) = v?.let { "${Math.round(it * 100)}%" } ?: "no answer"

    /** What the app would do for a message: search the web, search the files (a project's chat only), and the answer in words. */
    private class Act(val web: Boolean, val files: Boolean, val said: String)

    private fun act(wording: Int, i: Int, case: RouteCheck.Case, answers: (String) -> JSONObject?): Act = if (wording < 3) {
        val p = RouteCheck.probs(answers("$wording:$i")?.optJSONObject("needs"))
        Act(!RouteCheck.leftOut(p, RouteCheck.WEB), case.project && !RouteCheck.leftOut(p, RouteCheck.FILES), if (p == null) "no answer" else RouteCheck.route(p).said)
    } else {
        val web = yes(answers("3w:$i"), "web")
        val remark = if (case.project) yes(answers("3r:$i"), "remark") else null
        Act(web == null || web > RouteCheck.LEAVE_AT, case.project && (remark == null || remark < REMARK_AT),
            "needs the web ${pct(web)}" + if (case.project) ", only a remark ${pct(remark)}" else "")
    }

    /**
     * The trial in words, from the answers by request id (null: none): for each wording how many needed searches it
     * keeps and how many needless ones it makes, then each message it gets wrong.
     */
    fun lines(answers: (String) -> JSONObject?): List<String> = (1..3).flatMap { w ->
        var kept = 0
        var needless = 0
        val wrong = ArrayList<String>()
        for ((i, case) in RouteCheck.SET.withIndex()) {
            val a = act(w, i, case, answers)
            val lost = (case.want == RouteCheck.WEB && !a.web) || (case.want == RouteCheck.FILES && !a.files)
            val extraWeb = case.want != RouteCheck.WEB && a.web
            val extraFiles = case.project && case.want != RouteCheck.FILES && a.files
            if (case.want != RouteCheck.NOTHING && !lost) kept++
            needless += (if (extraWeb) 1 else 0) + (if (extraFiles) 1 else 0)
            val what = listOfNotNull("the needed search left out".takeIf { lost }, "the web searched needlessly".takeIf { extraWeb }, "the files searched needlessly".takeIf { extraFiles })
            if (what.isNotEmpty()) wrong += "– ${case.label} → ${case.want} expected; ${a.said}: ${what.joinToString(", ")}"
        }
        listOf("Wording $w (${NAMES[w - 1]}): needed searches kept $kept of $NEEDED, needless searches $needless of $NEEDLESS") + wrong
    }

    /** The trial asked of one loaded classification model on the phone. */
    fun measure(c: DeviceClient, model: String, stop: () -> Boolean = { false }, show: (Int, Int) -> Unit = { _, _ -> }): List<String> {
        val all = probes()
        val got = HashMap<String, JSONObject?>()
        for ((k, p) in all.withIndex()) {
            if (stop()) throw MediaException("Stopped")
            show(k, all.size)
            got[p.id] = try {
                val r = c.request("POST", "/v1/systemone", JSONObject().put("model", model).put("state", p.state).put("questions", p.questions), 60, log = false)
                if (r.ok) r.json().optJSONObject("answers") else null
            } catch (e: Exception) {
                if (stop()) throw MediaException("Stopped")
                null
            }
        }
        return lines { got[it] }
    }
}
