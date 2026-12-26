package app.tiinyremote

import org.json.JSONObject

/**
 * The decision model's second job (5.8.116, the first of its further uses): in a project's chat, each passage found
 * for a question is asked "does this help answer the question?" (a yes-or-no question on POST /v1/systemone, which
 * answers with how likely "yes" is). A passage with a clear no is left out; the order of the others stays.
 * Decided 26 Dec 2026: a fixed set of 16 pairs the model must pass first (14 right, at most one helpful passage
 * called no); a passage goes only at a no that is 75% sure; two passages always stay. Any failure: today's list.
 */
/** One further set of the Decision test, asked: right of [asked], what the app would have lost, and the missed ones in words (5.8.117). */
class SetResult(val right: Int = 0, val asked: Int = 0, val lost: Int = 0, val misses: List<String> = emptyList())

/** A text for a list: one line, cut to [n] characters. */
internal fun oneLine(s: String, n: Int) = s.replace(Regex("\\s+"), " ").trim().let { if (it.length > n) it.take(n - 1) + "…" else it }

object PassageCheck {
    /** A passage goes when "yes" is at most this likely (a no that is 75% sure, as [DecisionTest.EASY] for easy questions). */
    const val GOES_AT = 0.25
    /** So many passages always stay, whatever the answers. */
    const val KEEP = 2
    const val PASS_RIGHT = 14
    const val PASS_LOST = 1
    const val INSTRUCTIONS = "Does the passage contain information that helps answer the question?"

    /** What the decision model reads: the question, then the passage (cut to what one question may hold). */
    fun state(question: String, passage: String) =
        "A user's question:\n${question.trim().takeLast(600)}\n\nA passage from the user's own files:\n${passage.trim().take(1400)}"

    /** One pair of the set: a question, a passage, and whether the passage helps answer it. */
    class Pair3(val question: String, val passage: String, val helps: Boolean) {
        /** The pair in a list of missed ones. */
        val label get() = oneLine(question, 60) + " | " + oneLine(passage, 60)
    }

    /** A missed pair in words (5.8.117; the NAS agent writes the same line): what was expected and how likely the model found "yes". */
    fun missLine(label: String, helps: Boolean, yes: Double?): String =
        "$label → ${if (helps) "helps" else "doesn't help"} expected; " + (yes?.let { "yes ${Math.round(it * 100)}%" } ?: "no answer")

    /**
     * The set, fixed so results compare over time and between models. Eight passages help, eight don't; five of
     * those are near misses (the right topic, another fact than the one asked for), three have nothing to do with it.
     */
    val SET = listOf(
        Pair3("When does the rental contract for the flat end?", "The tenancy begins on 1 March 2024 and is concluded for a fixed term of three years. It ends on 28 February 2027 without notice being required.", true),
        Pair3("When does the rental contract for the flat end?", "The monthly rent is 1,850 francs including service charges. It is due on the first working day of each month and is paid by standing order.", false),
        Pair3("Wie hoch ist die Kaution?", "Der Mieter hinterlegt bei Vertragsbeginn eine Sicherheit von drei Monatsmieten auf einem Sperrkonto, das auf seinen Namen lautet.", true),
        Pair3("Wie hoch ist die Kaution?", "Haustiere dürfen nur mit schriftlicher Zustimmung der Vermieterin gehalten werden. Kleintiere wie Hamster oder Fische sind davon ausgenommen.", false),
        Pair3("Which torque do the wheel bolts need?", "Tighten the wheel bolts crosswise in two passes. Final torque: 120 Nm for steel rims, 110 Nm for alloy rims. Check again after 50 km.", true),
        Pair3("Which torque do the wheel bolts need?", "The spark plugs are tightened to 25 Nm on a cold engine. Use a little copper paste on the thread, never on the electrode.", false),
        Pair3("Who approved the budget for the second phase?", "Minutes, item 4: the steering committee approved the budget of the second phase (412,000 francs) with five votes to one. Ms Keller abstained.", true),
        Pair3("Who approved the budget for the second phase?", "Minutes, item 2: the budget of the first phase closed 3% under plan. The project lead thanked the team and presented the lessons learnt.", false),
        Pair3("What is the maximum dose for children under six?", "Children from two to six years: 5 ml up to three times a day, at most 15 ml in 24 hours. Not for children under two.", true),
        Pair3("What is the maximum dose for children under six?", "Adults and adolescents from twelve years: 15 ml up to four times a day. Do not take for longer than seven days without medical advice.", false),
        Pair3("Welche Frist gilt für die Kündigung des Abonnements?", "Das Abonnement verlängert sich jeweils um ein Jahr, wenn es nicht spätestens zwei Monate vor Ablauf schriftlich gekündigt wird.", true),
        Pair3("Welche Frist gilt für die Kündigung des Abonnements?", "Unser Kundendienst ist von Montag bis Freitag zwischen 8 und 18 Uhr erreichbar. Anfragen per E-Mail beantworten wir innert zweier Arbeitstage.", false),
        Pair3("How is the backup restored after a disk failure?", "Recovery: replace the failed disk, start the unit in maintenance mode and choose Restore from snapshot. The newest snapshot is offered first; the restore takes about two hours.", true),
        Pair3("How is the backup restored after a disk failure?", "The unit draws 18 W in operation and 6 W in standby. Place it where air can move freely; the fan starts above 45 °C.", false),
        Pair3("Which sample size did the study use?", "Methods: 248 patients were enrolled at four centres between 2021 and 2023; 231 completed the follow-up of twelve months.", true),
        Pair3("Which sample size did the study use?", "Discussion: larger studies are needed to confirm the effect. A sample of at least 600 patients would be required to detect a difference in mortality.", false),
    )

    /** Did a model pass the set? [right] of [asked], and how many helpful passages it called no ([lost]). */
    fun passed(right: Int, asked: Int, lost: Int): Boolean = asked >= SET.size && right >= PASS_RIGHT && lost in 0..PASS_LOST

    /** Why the switch can't be on, for a decision model's newest result; null: it passed. */
    fun whyNot(r: DecisionRecord?): String? = when {
        r == null || r.passAsked <= 0 -> "The decision model hasn't been asked the project-search set yet: run the Decision test first."
        !passed(r.passRight, r.passAsked, r.passLost) -> "${r.name} didn't pass the project-search set (${r.passRight} of ${r.passAsked} right, ${r.passLost} helpful called no; it needs $PASS_RIGHT and at most $PASS_LOST)."
        else -> null
    }

    /** How likely "yes" is for one pair, or null when the model gave no answer. */
    fun ask(c: DeviceClient, model: String, question: String, passage: String, timeoutSec: Int = 60, raw: (String) -> Unit = {}): Double? {
        val body = JSONObject().put("model", model).put("state", state(question, passage))
            .put("questions", JSONObject().put("helps", JSONObject().put("type", "noul").put("instructions", INSTRUCTIONS)))
        val r = c.request("POST", "/v1/systemone", body, timeoutSec, log = false)
        if (!r.ok) throw MediaException("${model.substringAfterLast('/')}: ${r.error()}")
        raw(r.text.take(300))
        return r.json().optJSONObject("answers")?.optJSONObject("helps")?.optDouble("noul")?.takeIf { !it.isNaN() }
    }

    /**
     * Which passages stay ([yes]: each one's likelihood of "yes", null: no answer, so it stays): those above
     * [GOES_AT], in their order; when fewer than [KEEP] would stay, the likeliest of the others come back.
     */
    fun keep(yes: List<Double?>): List<Int> {
        val stay = yes.indices.filter { yes[it]?.let { p -> p > GOES_AT } ?: true }.toMutableList()
        if (stay.size < minOf(KEEP, yes.size)) {
            val back = yes.indices.filter { it !in stay }.sortedByDescending { yes[it] ?: 0.0 }.take(minOf(KEEP, yes.size) - stay.size)
            stay += back
            stay.sort()
        }
        return stay
    }

    /** The set asked of one loaded classification model: right answers, and helpful passages called no. */
    fun measure(c: DeviceClient, model: String, stop: () -> Boolean = { false }, show: (Int) -> Unit = {}): SetResult {
        var right = 0
        var lost = 0
        var failed = false
        val misses = ArrayList<String>()
        for ((i, p) in SET.withIndex()) {
            if (stop()) throw MediaException("Stopped")
            show(i)
            // The first answer and the first failure go to the log, so a result can be traced.
            val yes = try {
                ask(c, model, p.question, p.passage) { if (i == 0) ApiLog.add("Decision test, project search: /v1/systemone answered: $it", "Test") }
            } catch (e: Exception) {
                if (stop()) throw MediaException("Stopped")
                if (!failed) { failed = true; ApiLog.add("Decision test, project search: ${e.message}", "Test", isProblem = true) }
                null
            }
            // Judged as the app would act: "goes" only at a clear no.
            val goes = yes != null && yes <= GOES_AT
            if (yes != null && goes != p.helps) right++ else misses += missLine(p.label, p.helps, yes)
            if (p.helps && goes) lost++
        }
        return SetResult(right, SET.size, lost, misses)
    }

    /**
     * The passages found for [question], without those the decision model clearly says don't help. [decider]: the
     * loaded decision model that passed the set, else null (then, as on any failure or a slow answer, [found] as it is).
     */
    fun apply(c: DeviceClient, decider: ModelInfo?, question: String, found: Retrieval): Retrieval {
        if (decider == null || found.passages.size <= KEEP) return found
        return try {
            val t0 = System.currentTimeMillis()
            val yes = found.passages.map { (_, text) ->
                // The whole check may take 10 s at most: beside a model at work an answer can take long.
                val left = 10_000 - (System.currentTimeMillis() - t0)
                if (left < 1000) null else runCatching { ask(c, decider.id, question, text, timeoutSec = minOf(5, (left / 1000).toInt())) }.getOrNull()
            }
            val stay = keep(yes)
            if (stay.size == found.passages.size) found
            else {
                ApiLog.add("Project search: ${decider.name} left out ${count(found.passages.size - stay.size, "passage")} of ${found.passages.size} as not helping the question", "Chat")
                Retrieval(stay.map { found.passages[it] }, found.how + ", checked by ${decider.name}")
            }
        } catch (e: Exception) {
            ApiLog.add("Project search: the decision model's check failed (${e.message}); kept the passages as found", "Chat")
            found
        }
    }
}
