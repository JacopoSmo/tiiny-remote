package app.tiinyremote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// What a review proposes: the votes of the reviewers, kept until you accept or drop them.

private fun Recs.proposalsFile(ctx: Context) = File(ctx.filesDir, "recommendations-proposals.json")
internal fun Recs.reviewFile(ctx: Context) = File(ctx.filesDir, "recommendations-review.json")
private fun Recs.reviewPrefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("recs_review", Context.MODE_PRIVATE)

internal fun Recs.keepProposals(ctx: Context, list: List<RecReview.Proposal>) {
    _proposals.value = list
    runCatching {
        if (list.isEmpty()) proposalsFile(ctx).delete()
        else proposalsFile(ctx).writeText(JSONArray().apply { list.forEach { put(it.json()) } }.toString())
    }
}

/** A proposal still fits when the set's picks for its function are the ones it was made against. */
internal fun Recs.loadProposals(ctx: Context) {
    val a = runCatching { JSONArray(proposalsFile(ctx).readText()) }.getOrNull() ?: return
    val base = basePicks()
    _proposals.value = (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { o -> RecReview.Proposal.from(o) } }.filter { it.now == base[it.task].orEmpty() }
}

/**
 * A review begins: who is expected to answer ([expected], reviewers' names), the Store's ids it sees and how many of
 * your marks there are now. An unfinished review before it is dropped: its answers were for another question.
 */
fun Recs.beginReview(ctx: Context, expected: List<String>, storeIds: Set<String>, marks: Int, scope: Set<String> = emptySet()) = synchronized(reviewLock) {
    reviewFile(ctx).writeText(JSONObject().put("at", System.currentTimeMillis()).put("expected", JSONArray(expected))
        .put("ids", JSONArray(storeIds.toList())).put("marks", marks).put("rules", RULES).put("scope", JSONArray(scope.toList())).put("votes", JSONObject()).toString())
}

/** One reviewer's answers ([got]: function → its picks) go into the running review. One that began before 5.8.115 counts alone. */
internal fun Recs.vote(ctx: Context, by: String, got: Map<String, List<Rec>>) = synchronized(reviewLock) {
    val o = runCatching { JSONObject(reviewFile(ctx).readText()) }.getOrNull()
        ?: JSONObject().put("at", System.currentTimeMillis()).put("expected", JSONArray(listOf(by))).put("votes", JSONObject())
    val v = JSONObject()
    got.forEach { (task, picks) -> v.put(task, JSONArray().apply { picks.forEach { put(JSONObject().put("id", it.id).put("why", it.why)) } }) }
    o.getJSONObject("votes").put(by, v)
    reviewFile(ctx).writeText(o.toString())
}

/**
 * The review's end: once every expected reviewer has answered ([force]: now, with those who have; also by itself
 * 36 hours after it began), their answers become proposals. Returns what to tell the user.
 */
fun Recs.settle(ctx: Context, force: Boolean): String = synchronized(reviewLock) {
    val o = runCatching { JSONObject(reviewFile(ctx).readText()) }.getOrNull() ?: return NO_REVIEW
    val expected = o.optJSONArray("expected")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
    val vo = o.getJSONObject("votes")
    val names = vo.keys().asSequence().toList()
    val old = System.currentTimeMillis() - o.optLong("at") > 36 * 3_600_000L
    if (!force && !old && !names.containsAll(expected)) return "${names.size} of ${expected.size} reviewers have answered; the changes are put to you when all have."
    if (names.isEmpty()) { reviewFile(ctx).delete(); return "No reviewer answered: the recommendations stay as they are." }
    // In the order they were expected, so the first reviewer's wording stands where several agree.
    val votes = LinkedHashMap<String, Map<String, List<Rec>>>()
    for (who in expected.filter { it in names } + names.filter { it !in expected }) {
        val v = vo.getJSONObject(who)
        votes[who] = v.keys().asSequence().associateWith { task ->
            v.getJSONArray(task).let { a -> (0 until a.length()).map { a.getJSONObject(it) }.map { Rec(task, it.getString("id"), it.optString("why")) } }
        }
    }
    val out = RecReview.outcome(basePicks(), votes) { key -> TASKS.firstOrNull { it.key == key }?.label ?: key }
    keepProposals(ctx, out.proposals)
    out.dropped.forEach { ApiLog.add("Recommendation review: not proposed. $it", "Models") }
    // Functions asked about that no reviewer answered for (a round every one of them failed, 5.8.127): the next
    // review looks at them again. Until then their Store models counted as seen, so they were skipped.
    val missed = RecReview.missed(o.optJSONArray("scope")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(), votes.values.map { it.keys })
    if (missed.isNotEmpty()) ApiLog.add("Recommendation review: no reviewer answered for ${missed.joinToString(", ") { k -> TASKS.firstOrNull { it.key == k }?.label ?: k }}; the next review looks at ${if (missed.size == 1) "it" else "them"} again", "Models")
    reviewPrefs(ctx).edit().putStringSet("missed", missed).apply()
    o.optJSONArray("ids")?.let { a ->
        reviewPrefs(ctx).edit().putStringSet("seen", (0 until a.length()).map { a.getString(it) }.toSet())
            .putLong("at", o.optLong("at")).putInt("marks", o.optInt("marks")).putInt("rules", o.optInt("rules", 1)).apply()
    }
    reviewFile(ctx).delete()
    val who = votes.keys.joinToString(", ")
    val summary = if (out.proposals.isEmpty()) "Reviewed by $who: no change proposed; the picks stand."
        else "Reviewed by $who: " + count(out.proposals.size, "change") + " proposed (" + out.proposals.joinToString("; ") { p ->
            (TASKS.firstOrNull { it.key == p.task }?.label ?: p.task) + " → " + p.picks.joinToString(", ") { it.id.substringAfterLast('/') }
        } + "). Nothing changes until you accept it in 👍 Recommended models."
    ApiLog.add("Recommendations: $summary" + (if (out.dropped.isEmpty()) "" else " Not proposed: ${out.dropped.size} (above)."), "Models")
    summary
}

/** A review that was stopped or failed on the phone: its half-given answers are dropped. */
fun Recs.dropReview(ctx: Context) = synchronized(reviewLock) { reviewFile(ctx).delete(); Unit }

/** You accept [p]: its function's picks go into the set; the other functions stay. */
fun Recs.accept(ctx: Context, p: RecReview.Proposal) {
    // The pick's reason says where it is from; the set keeps its date and maker (a new date made every tool take its
    // recommended model anew once, as for a new set).
    val day = java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.ENGLISH))
    val now = p.now.toSet()
    val picks = p.picks.map { r -> if (r.id in now) r else r.copy(why = r.why + " (review by ${p.by.joinToString(" and ")}, accepted $day)") }
    val merged = TASKS.flatMap { t -> if (t.key == p.task) picks else _base.value.recs.filter { it.task == t.key } }
    save(ctx, _base.value.copy(recs = merged, approved = true))
    keepProposals(ctx, _proposals.value.filter { it.task != p.task })
    ApiLog.add("Recommendations: you accepted ${TASKS.firstOrNull { it.key == p.task }?.label ?: p.task} → ${p.picks.joinToString(", ") { it.id.substringAfterLast('/') }} (proposed by ${p.by.joinToString(", ")})", "Models")
}

/** You keep the set's pick: the proposal goes. */
fun Recs.keep(ctx: Context, p: RecReview.Proposal) {
    keepProposals(ctx, _proposals.value.filter { it.task != p.task })
    ApiLog.add("Recommendations: you kept the pick for ${TASKS.firstOrNull { it.key == p.task }?.label ?: p.task} (proposed: ${p.picks.first().id.substringAfterLast('/')})", "Models")
}

/**
 * The functions the next review looks at ([RecReview.changed]): all the first time, later those where the Store,
 * your tests ([newestTest]: the newest result's time) or your marks ([marks]: how many there are) have something new.
 */
fun Recs.reviewScope(ctx: Context, store: List<StoreModel>, newestTest: Long, marks: Int): Set<String> {
    val pr = reviewPrefs(ctx)
    // A review made under older rules counts as none: the next one looks at every function again ([RULES]).
    val seen = if (pr.getInt("rules", 1) < RULES) emptySet() else pr.getStringSet("seen", null).orEmpty()
    return RecReview.changed(ROUNDS.map { (keys, fits) -> keys to store.filter(fits).map { it.id } }, seen,
        testsNewer = newestTest > pr.getLong("at", 0L), marksNewer = marks != pr.getInt("marks", 0)) +
        // What the last review asked about and got no answer for (5.8.127).
        pr.getStringSet("missed", null).orEmpty().filter { k -> TASKS.any { it.key == k } }
}
