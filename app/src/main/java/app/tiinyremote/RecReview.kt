package app.tiinyremote

import org.json.JSONArray
import org.json.JSONObject

/**
 * The review by the Tiiny's AI since 5.8.115 (R3 of the recommendations rework): it no longer writes a new set. Two or
 * three reviewers answer in turn; where they agree on a pick other than the set's, and the pick names its evidence,
 * the change is PROPOSED, and you accept it or keep the set as it is. Pure reckoning here; Recs keeps the state.
 */
object RecReview {
    /**
     * One proposed change: [task]'s picks would become [picks] (the first reviewer's who named that first pick);
     * [by]: the reviewers who named it, of [of] who answered for this function; [now]: the set's picks it replaces.
     */
    data class Proposal(val task: String, val picks: List<Rec>, val by: List<String>, val of: Int, val now: List<String>) {
        /** Fewer than two reviewers stand behind it (only one answered, or only one model could review). */
        val alone get() = by.size < 2

        fun json(): JSONObject = JSONObject().put("task", task).put("of", of).put("by", JSONArray(by)).put("now", JSONArray(now))
            .put("picks", JSONArray().apply { picks.forEach { put(JSONObject().put("id", it.id).put("why", it.why)) } })

        companion object {
            fun from(o: JSONObject): Proposal? = runCatching {
                val p = o.getJSONArray("picks")
                val task = o.getString("task")
                Proposal(
                    task, (0 until p.length()).map { p.getJSONObject(it) }.map { Rec(task, it.getString("id"), it.optString("why")) },
                    o.getJSONArray("by").let { a -> (0 until a.length()).map { a.getString(it) } }, o.optInt("of", 1),
                    o.getJSONArray("now").let { a -> (0 until a.length()).map { a.getString(it) } },
                )
            }.getOrNull()?.takeIf { it.picks.isNotEmpty() }
        }
    }

    /**
     * Does a pick's reason name its evidence? A figure (a benchmark's number, a mark or a speed measured here) or the
     * tests on this Tiiny. "Maker's claim, unconfirmed", "newer generation" and an empty reason name none.
     */
    fun evidence(why: String): Boolean = why.any { it.isDigit() } || Regex("(?i)\\b(measured|your tests?|tested here)\\b").containsMatchIn(why)

    /** What became of the reviewers' answers: the changes to put to the user, and what was left out, in words for the log. */
    class Outcome(val proposals: List<Proposal>, val dropped: List<String>)

    /**
     * [base]: the set's picks per function, first pick first. [votes]: reviewer → function → its picks, in the order
     * the reviewers answered. A change is one where the reviewers' first pick differs from the set's, or, with the
     * first pick confirmed, their second pick does. With two or more answers for a function it needs two who agree;
     * with one answer it is proposed and marked. [label]: a function's name for the log.
     */
    fun outcome(base: Map<String, List<String>>, votes: Map<String, Map<String, List<Rec>>>, label: (String) -> String = { it }): Outcome {
        val out = ArrayList<Proposal>()
        val dropped = ArrayList<String>()
        val tasks = votes.values.flatMap { it.keys }.distinct()
        for (task in tasks) {
            val now = base[task].orEmpty()
            val answers = votes.mapNotNull { (who, v) -> v[task]?.filter { it.id.isNotBlank() }?.takeIf { it.isNotEmpty() }?.let { who to it } }
            if (answers.isEmpty()) continue
            // What each reviewer would change: the first pick, or (first confirmed) the second. Null: no change.
            fun change(picks: List<Rec>): String? = when {
                picks[0].id != now.getOrNull(0) -> "1:" + picks[0].id
                picks.size > 1 && picks[1].id != now.getOrNull(1) -> "2:" + picks[1].id
                else -> null
            }
            val groups = answers.mapNotNull { (who, picks) -> change(picks)?.let { Triple(it, who, picks) } }.groupBy { it.first }
            if (groups.isEmpty()) continue
            val (key, agreed) = groups.maxByOrNull { it.value.size }!!.let { it.key to it.value }
            val name = key.substring(2).substringAfterLast('/')
            if (answers.size >= 2 && agreed.size < 2) {
                dropped += "${label(task)}: the reviewers didn't agree (${groups.entries.joinToString(", ") { (k, l) -> k.substring(2).substringAfterLast('/') + " by " + l.joinToString(" and ") { it.second } }})"
                continue
            }
            val picks = agreed.first().third.distinctBy { it.id }.take(2)
            val decisive = if (key.startsWith("1:")) picks[0] else picks[1]
            // The reason of any reviewer who agreed may carry the evidence.
            val reasons = agreed.mapNotNull { t -> t.third.firstOrNull { it.id == decisive.id }?.why }
            if (reasons.none { evidence(it) }) {
                dropped += "${label(task)}: $name was named without evidence (\"${reasons.firstOrNull().orEmpty().take(60)}\")"
                continue
            }
            val best = reasons.first { evidence(it) }
            out += Proposal(task, picks.map { if (it.id == decisive.id) it.copy(why = best) else it }, agreed.map { it.second }, answers.size, now)
        }
        return Outcome(out, dropped)
    }

    /**
     * The functions a review has to look at: all of them the first time ([seen] empty), else those of a round whose
     * kinds got a Store model not seen before, the functions the tests rank when a test result is newer than the last
     * review, and the functions marks are given for when a mark was added. Empty: nothing changed.
     * [rounds]: each round's functions with the Store ids of its kinds.
     */
    fun changed(
        rounds: List<Pair<List<String>, List<String>>>, seen: Set<String>, testsNewer: Boolean, marksNewer: Boolean,
        ranked: Set<String> = RecRank.RANKED.toSet(), marked: Set<String> = MARKED,
    ): Set<String> {
        if (seen.isEmpty()) return rounds.flatMap { it.first }.toSet()
        val out = HashSet<String>()
        for ((keys, ids) in rounds) if (ids.any { it !in seen }) out += keys
        if (testsNewer) out += ranked
        if (marksNewer) out += marked
        return out
    }

    /** The functions a review asked about ([scope]) that no reviewer answered for ([voted]: each reviewer's functions). */
    fun missed(scope: List<String>, voted: List<Set<String>>): Set<String> = scope.toSet() - voted.flatten().toSet()

    /** The functions whose results get your own 👍/👎 (Create's kinds). */
    val MARKED = setOf("image", "edit", "speech", "speechfast", "clone", "dialogue", "voicechange", "song", "loop", "video", "mesh", "vector")
}
