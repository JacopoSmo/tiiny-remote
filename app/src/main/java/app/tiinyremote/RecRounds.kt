package app.tiinyremote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import app.tiinyremote.Recs.Round

// A review's rounds: the questions, the models' lookups, and reading the answers, on the phone or from the NAS.

/**
 * Who reviews (5.8.115): up to three chat models on the Tiiny, each asked in turn: the set's careful chat picks
 * as they stand (your tests' pick first), then the largest others that think. A change needs two who agree.
 */
fun Recs.reviewers(models: List<ModelInfo>): List<ModelInfo> {
    val chats = models.filter { it.isChat }
    val picks = _set.value.recs.filter { it.task == "chat" }.mapNotNull { r -> chats.firstOrNull { it.id == r.id } }
    val rest = chats.filter { it.thinks }.sortedByDescending { it.npuUsage ?: 0.0 }
    return (picks + listOfNotNull(reviewer(models)) + rest).distinctBy { it.id }.take(3)
}

/** The store as lines for the model: short, one per model, the description cut. */
private fun Recs.storeLines(store: List<StoreModel>): String = store.joinToString("\n") { m ->
    listOfNotNull(
        m.id, m.type, m.params.ifBlank { null }, m.npuUsage?.let { "${Math.round(it)}% NPU" },
        if (m.sizeBytes > 0) gbOf(m.sizeBytes) else null,
        m.contextWindow?.let { "${it / 1024}k ctx" }, m.supported.joinToString(", ").ifBlank { null },
        m.versionLabel.ifBlank { null }, m.desc.replace('\n', ' ').take(220).ifBlank { null },
    ).joinToString(" · ")
}

/** The review's question: the tasks, the current picks, the Store and what was measured here. */
fun Recs.userPrompt(store: String, measured: String, of: List<RecTask> = TASKS, budget: String = ""): String {
    val keys = of.map { it.key }.toSet()
    val tasks = of.joinToString("\n") {
        "${it.key}: ${it.label} (${it.what})" + (if (it.kept) " — KEPT LOADED" else "") +
            (if (it.bench.isNotBlank()) " — judged by: ${it.bench}" else "")
    }
    val current = _base.value.recs.filter { it.task in keys }.joinToString("\n") { "${it.task}: ${it.id} (${it.why})" }
    return "Tasks:\n$tasks\n\nCurrent recommendations (keep a pick if nothing in the store is clearly better):\n$current\n\n" +
        (if (budget.isNotBlank()) "$budget\n\n" else "") + store + (if (measured.isNotBlank()) "\n\n$measured" else "")
}

/**
 * The NPU budget as the review should see it, from facts measured here: a load that would fill the NPU to 100 %
 * hangs (so 1 point stays free, NPU_MARGIN), and the Tiiny's share of 100 % is about 96 % of its memory (46.8 of
 * 49 GB on 2 Dec). [shares]: the shares of the models on the Tiiny as it reports them (the Store's are rounded up
 * at times: Qwen3-Embedding-0.6B 2 % in the Store, 1 % loaded).
 */
internal fun Recs.budget(store: List<StoreModel>, alsoKept: List<String> = emptyList(), shares: Map<String, Double> = emptyMap()): String {
    val share = store.associate { it.id to it.npuUsage } + shares.mapValues { it.value as Double? }
    // Plus what Always ready keeps besides the picks (the decision model, d3-lite, for Thinking on Auto).
    val kept = (TASKS.filter { it.kept }.mapNotNull { t -> first(t.key)?.let { r -> Triple(t.label, r.id, share[r.id]) } } +
        alsoKept.map { Triple("Always ready", it, share[it]) }).distinctBy { it.second }
    if (kept.isEmpty()) return ""
    val sum = kept.sumOf { it.third ?: 0.0 }
    val room = 100 - NPU_MARGIN
    val chat = _base.value.recs.filter { it.task == "chat" }.mapNotNull { r -> share[r.id]?.let { r.id.substringAfterLast('/') to it } }
    val need = chat.maxOfOrNull { it.second }
    return "NPU budget: a load that fills the NPU to 100% hangs, so at most ${Math.round(room)}% may be used together. " +
        "The kept-loaded models take ${Math.round(sum)}% together (" +
        kept.joinToString(", ") { "${it.first}: ${it.second.substringAfterLast('/')} ${it.third?.let { s -> "${Math.round(s)}%" } ?: "?"}" } +
        "), which leaves up to ${Math.round(room - sum)}% for a main model." +
        (if (need != null) " The careful chat picks (${chat.joinToString { "${it.first} ${Math.round(it.second)}%" }}) must " +
            "fit beside all of them: the kept-loaded models may take at most ${Math.round(room - need)}% together. Where a " +
            "kept-loaded pick would take the total over that, the smaller good-enough model wins." else "")
}

/** The review's rounds for [store]; what was measured here (chat models) goes only in the first. */
fun Recs.rounds(
    store: List<StoreModel>, measured: String, measuredNames: Set<String> = emptySet(), alsoKept: List<String> = emptyList(),
    shares: Map<String, Double> = emptyMap(),
    /** The functions to look at (5.8.115, [reviewScope]); null: all. A round with none of them isn't asked. */
    only: Set<String>? = null,
    /** Your own 👍/👎 per model, for the rounds whose results get marks (part of each model's fact sheet). */
    marks: String = "",
): List<Round> = ROUNDS.withIndex().mapNotNull { (n, round) ->
    val (all, fits) = round
    val keys = all.filter { only == null || it in only }
    if (keys.isEmpty()) return@mapNotNull null
    val tasks = TASKS.filter { it.key in keys }
    // Every Store model of these kinds is a candidate (5.8.126, his choice of 26 and 27 Dec 2026): also one with
    // "abliterated", "heretic" or "uncensored" in its id, which the review left out before.
    val part = store.filter(fits)
    if (part.isEmpty()) null
    else Round(keys, tasks.joinToString(", ") { it.label },
        userPrompt("Store (${part.size} models of these kinds):\n${storeLines(part)}",
            listOf(if (n == 0) measured else "", if (keys.any { it in RecReview.MARKED }) marks else "").filter { it.isNotBlank() }.joinToString("\n\n"),
            tasks, budget(store, alsoKept, shares)),
        // Chat models are the most and the most measured: more of them looked up.
        candidates(part, keys, measuredNames, if (n == 0) 14 else 8), compareQueries(tasks, part, keys, measuredNames))
}

/**
 * Has [model] (loaded already) review the Store. Thinks first (high effort); the answer is checked: only ids in the
 * Store and known tasks are kept, at most two per task. Since 5.8.115 its answers are one reviewer's vote
 * ([beginReview] before the first reviewer, [settle] after the last): nothing is written into the set here.
 * [only]: the functions to look at. Returns where the review stands.
 */
fun Recs.update(ctx: Context, c: DeviceClient, model: ModelInfo, store: List<StoreModel>, p: Progress, measured: String = "",
           measuredNames: Set<String> = emptySet(), settings: AppSettings? = null, alsoKept: List<String> = emptyList(),
           shares: Map<String, Double> = emptyMap(), only: Set<String>? = null, marks: String = ""): String {
    val mode = Tools.thinkingMode(c, model.id)
    val rs = rounds(store, measured, measuredNames, alsoKept, shares, only, marks)
    ApiLog.add("Recommendation review started: ${model.name} reviews ${store.size} Store models for ${count(rs.sumOf { it.keys.size }, "function")}, in ${count(rs.size, "round")}", "Models")
    val allFound = ArrayList<String>()
    val answers = rs.withIndex().map { (n, r) ->
        if (p.cancelled()) throw MediaException("Stopped")
        // The web's findings on the round's candidates, before the question.
        val found = if (settings == null) "" else research(settings, r.research, p).also { allFound.add(it) }
        val compared = if (settings == null) "" else compare(settings, r.compare, p)
        val prompt = r.prompt + (if (found.isBlank()) "" else "\n\n$RESEARCH_HEAD\n$found") +
            (if (compared.isBlank()) "" else "\n\n$COMPARE_HEAD\n$compared")
        try {
            Work.labelled("Reviewing the recommended models (${n + 1} of ${rs.size}: ${r.label})") {
                round(c, model, mode, prompt, "${n + 1} of ${rs.size}", p, settings, r.research.map { shortName(it.id) })
            }
        } catch (e: Exception) {
            // Any failure of one round (a broken connection too, 5.8.28) costs that round, not the whole review.
            if (p.cancelled() || e is kotlinx.coroutines.CancellationException) throw e
            ApiLog.add("Recommendation review, round ${n + 1} (${r.label}): ${e.message}; those picks stay", "Models", isProblem = true)
            null
        }
    }
    if (p.cancelled()) throw MediaException("Stopped")
    keepFindings(ctx, allFound)
    return apply(ctx, model.name, rs, answers, store.map { it.id }.toSet())
}

/**
 * The rounds' answers into the set: only ids in the Store and the round's own tasks, at most two per task; a task
 * not answered keeps its picks. Returns what changed. Used by the review on the phone and by one done on the NAS.
 */
fun Recs.apply(ctx: Context, by: String, rs: List<Round>, answers: List<JSONArray?>, ids: Set<String>): String {
    val got = LinkedHashMap<String, List<Rec>>()
    var named = 0 // functions a pick from the Store was named for (the kept ones below don't count)
    rs.zip(answers).forEach { (r, arr) ->
        arr ?: return@forEach
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .map { Rec(it.optString("task"), it.optString("id"), it.optString("why").take(100)) }
            .filter { it.task in r.keys && it.id in ids }
            .groupBy { it.task }.forEach { (t, l) -> got[t] = l.distinctBy { it.id }.take(2); named++ }
        // A round that was answered but names nothing for one of its functions keeps that function's picks
        // (5.8.115): said as this reviewer's vote, so one who proposes a change there isn't taken for the only one.
        val base = _base.value.recs.groupBy { it.task }
        for (key in r.keys) if (key !in got) base[key]?.takeIf { it.isNotEmpty() }?.let { got[key] = it }
    }
    // Every list empty (nothing better found) isn't a failure; no list at all is.
    if (named == 0 && answers.none { it != null && it.length() == 0 }) throw MediaException("$by named no model from the Store. Try again, or with another model.")
    // 5.8.115: nothing is written into the set here. The answers count as this reviewer's vote; what the
    // reviewers agree on, with evidence, is proposed (settle), and the user accepts it or keeps the pick.
    vote(ctx, by, got)
    ApiLog.add("Recommendation review: $by answered for ${got.size} of ${rs.sumOf { it.keys.size }} functions asked", "Models")
    return settle(ctx, force = false)
}

/**
 * The list in an answer: its JSON object's "recs" (thinking left out); null if there's none. An object without
 * "recs" ("{}", as a review answered when it found nothing better) is an empty list: the picks stay.
 */
fun Recs.recsOf(raw: String): JSONArray? {
    val text = raw.withoutThinking()
    val start = text.indexOf('{')
    val end = text.lastIndexOf('}')
    if (start !in 0 until end) return null
    val o = runCatching { JSONObject(text.substring(start, end + 1)) }.getOrNull() ?: return null
    return o.optJSONArray("recs") ?: if (o.length() == 0) JSONArray() else null
}

// ---------- on the NAS (🌙 Tonight): the rounds sent, the answers read when the job comes back ----------

/**
 * What a review on the NAS asked, one file per job (5.7.9): with one file, a second review queued before the first
 * came back overwrote it, and the first one's import deleted it, so the second came back to nothing.
 */
private fun Recs.pending(ctx: Context, job: String) = File(ctx.filesDir, "recommendations-pending-${job.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)}.json")
/** Before 5.7.9: one file for whichever review was sent last. */
private fun Recs.legacyPending(ctx: Context) = File(ctx.filesDir, "recommendations-pending.json")

/** Sent to the NAS as job [job]: the rounds and the Store's ids are kept, to read the answers by when they come back. */
fun Recs.sent(ctx: Context, job: String, rs: List<Round>, ids: Set<String>) {
    // Left-overs of reviews that never came back (deleted in the queue): gone after 30 days.
    ctx.filesDir.listFiles { f -> f.name.startsWith("recommendations-pending") }?.forEach { f ->
        if (System.currentTimeMillis() - f.lastModified() > 30L * 86_400_000) f.delete()
    }
    val a = JSONArray()
    rs.forEach { r -> a.put(JSONObject().put("keys", JSONArray(r.keys)).put("label", r.label)) }
    pending(ctx, job).writeText(JSONObject().put("rounds", a).put("ids", JSONArray(ids.toList())).toString())
}

/** The NAS's answers ("texts", one per round) into the set. */
fun Recs.fromNas(ctx: Context, job: String, by: String, texts: JSONArray?, research: JSONArray? = null): String {
    research?.let { a -> keepFindings(ctx, (0 until a.length()).map { a.optString(it) }) }
    val file = pending(ctx, job).takeIf { it.exists() } ?: legacyPending(ctx)
    val p = runCatching { JSONObject(file.readText()) }.getOrNull()
        ?: throw MediaException("The review came back, but the app no longer knows what it asked; nothing changed.")
    val ra = p.getJSONArray("rounds")
    val rs = (0 until ra.length()).map { ra.getJSONObject(it) }.map { o ->
        Round((0 until o.getJSONArray("keys").length()).map { o.getJSONArray("keys").getString(it) }, o.optString("label"), "")
    }
    val ids = p.getJSONArray("ids").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
    val answers = rs.indices.map { i -> texts?.optString(i).orEmpty().let { if (it.isBlank()) null else recsOf(it) } }
    rs.zip(answers).forEachIndexed { i, (r, a) -> if (a == null) ApiLog.add("Recommendation review on the NAS, round ${i + 1} (${r.label}): no list; those picks stay", "Models", isProblem = true) }
    return apply(ctx, by, rs, answers, ids).also { file.delete(); nasNote.value = "🌙 Done on the NAS: $it" }
}

/** The review's lookup tools (the NAS agent 2.6.4 offers the same). */
private fun Recs.lookupTools(): JSONArray {
    fun fn(name: String, desc: String, arg: String, argDesc: String) = JSONObject().put("type", "function").put("function",
        JSONObject().put("name", name).put("description", desc).put("parameters", JSONObject().put("type", "object")
            .put("properties", JSONObject().put(arg, JSONObject().put("type", "string").put("description", argDesc)))
            .put("required", JSONArray().put(arg))))
    return JSONArray()
        .put(fn("web_search", "Search the web. Best with a benchmark or leaderboard and model names, e.g. 'OmniDocBench " +
            "GLM-OCR Unlimited-OCR' or 'Qwen3.8-27B GPQA Diamond'. Returns titles, addresses and snippets.", "query", "What to search for"))
        .put(fn("read_page", "Read a page found by web_search: returns its sentences and table rows with numbers that " +
            "name a model or a benchmark (the rest is left out).", "url", "The page's full address"))
        .put(fn("model_card", "A Hugging Face model's benchmark numbers: from its card, or from the card of the model it " +
            "was made from. Give the exact id, e.g. 'Qwen/Qwen3.8-27B'.", "id", "The exact model id"))
}

/** Videos and social posts aren't worth a lookup. */
private val NO_LOOKUP = listOf("youtube.com", "youtu.be", "reddit.com", "x.com", "twitter.com", "facebook.com", "tiktok.com", "instagram.com")

/** One lookup for the review; what the model reads (at most 4000 characters). */
internal fun Recs.lookup(settings: AppSettings, name: String, a: JSONObject, names: List<String>): String = when (name) {
    "web_search" -> {
        val q = a.optString("query").trim().take(200)
        if (q.isEmpty()) "No query given."
        else WebSearch.search(settings, q, 10).hits
            .filter { h -> !onSite(h.url, NO_LOOKUP) }
            .take(8).withIndex().joinToString("\n") { (n, h) -> "${n + 1}. ${h.title} — ${h.url}\n   ${h.snippet.take(300)}" }
            .ifBlank { "Nothing found." }
    }
    "read_page" -> {
        val url = a.optString("url").trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) "Give a full address from web_search."
        else {
            val text = WebSearch.read(url, 300_000)
            val want = names.map { namePattern(it) }
            val keep = text.split(Regex("(?<=[.!?])\\s+|\\s{2,}")).map { it.trim() }.filter { t ->
                t.length in 15..400 && NUMBER.containsMatchIn(t) && (BENCH.containsMatchIn(t) || want.any { it.containsMatchIn(t) })
            }.distinct().joinToString("\n")
            keep.ifBlank { "No sentences with numbers on models or benchmarks. The page begins: " + text.take(1200) }.take(4000)
        }
    }
    "model_card" -> {
        val id = a.optString("id").trim()
        if (!HF_ID.matches(id)) "Give the exact id, e.g. Qwen/Qwen3.8-27B."
        else researchIds(settings, listOf(id to id.substringAfterLast('/')), null).take(4000)
    }
    else -> "No tool $name."
}

/** The log's line for one lookup of a review: which it was and how long what it asked for is, never the words (5.9.1). */
internal fun Recs.lookupSaid(round: String, used: Int, name: String, asked: String, carriedOut: Boolean, most: Int): String =
    "Recommendation review, round $round: " + if (carriedOut) "lookup $used: $name, ${count(asked.length, "character")}"
    else "$name asked for past the limit of $most lookups: not carried out"

/**
 * One round: the model thinks, looks things up as it decides (up to [LOOKUPS], when [settings] allow searching),
 * then answers with its JSON; no list after thinking: asked once more without thinking.
 */
private fun Recs.round(
    c: DeviceClient, model: ModelInfo, mode: String, user: String, which: String, p: Progress,
    settings: AppSettings? = null, names: List<String> = emptyList(),
): JSONArray {
    val msgs = JSONArray()
        .put(JSONObject().put("role", "system").put("content", SYSTEM))
        .put(JSONObject().put("role", "user").put("content", user))
    val most = if (settings == null) 0 else LOOKUPS
    var used = 0
    var told = false
    var think = true
    var thought = 0
    var lastShown = 0L
    repeat(most + 3) {
        val toolsOn = used < most && think
        // Thinking gets room of its own: with 8000 tokens a 27B model thought until the cap (as on the NAS).
        val body = JSONObject().put("model", model.id).put("stream", true).put("messages", msgs)
            .put("max_tokens", if (think) NightShift.RECS_THINK_TOKENS else 8000)
            .also { b -> Tools.thinking(b, mode, think, effort = "high"); if (toolsOn) b.put("tools", lookupTools()) }
        thought = 0
        val t0 = System.nanoTime()
        val done = try {
            c.streamChat(body, { content, reasoning ->
                thought += content.length + reasoning.length
                val now = System.currentTimeMillis()
                if (now - lastShown > 1500) {
                    lastShown = now
                    p.update("${model.name}, round $which: " + (if (think) "thinking it over (${thought / 1000}k characters)" else "writing the list") +
                        (if (used > 0) ", $used lookups" else ""), null)
                }
            }, { p.cancelled() }).also { if (!it.ended) throw java.io.IOException("the answer stopped before its end") }
        } catch (e: Exception) {
            if (p.cancelled()) throw MediaException("Stopped")
            if (!think) throw e
            ApiLog.add("Recommendation review, round $which: ${e.message}; asking again without thinking", "Models")
            think = false
            msgs.put(JSONObject().put("role", "user").put("content", "Now answer with the JSON only."))
            return@repeat
        }
        if (p.cancelled()) throw MediaException("Stopped")
        val secs = (System.nanoTime() - t0) / 1_000_000_000L
        if (done.calls.isNotEmpty() && toolsOn) {
            val calls = JSONArray()
            done.calls.forEachIndexed { k, call ->
                if (call.id.isBlank()) call.id = "call_${used + k}"
                calls.put(JSONObject().put("id", call.id).put("type", "function").put("function",
                    JSONObject().put("name", call.name).put("arguments", call.args.toString().ifBlank { "{}" })))
            }
            msgs.put(JSONObject().put("role", "assistant").put("content", done.content).put("tool_calls", calls))
            for (call in done.calls) {
                val a = runCatching { JSONObject(call.args.toString().ifBlank { "{}" }) }.getOrDefault(JSONObject())
                val what = a.optString("query").ifBlank { a.optString("url") }.ifBlank { a.optString("id") }
                p.update("${model.name}, round $which: looking up ${what.take(60)}", null)
                // Past the limit the call isn't carried out, isn't counted and is said as such (5.9.1, as on the NAS).
                val can = used < most
                val res = if (can) runCatching { lookup(settings!!, call.name, a, names) }.getOrElse { "That didn't work: ${it.message}" }
                else "No more lookups in this round: answer now."
                if (can) used++
                ApiLog.add(lookupSaid(which, used, call.name, what, can, most), "Models")
                msgs.put(JSONObject().put("role", "tool").put("tool_call_id", call.id).put("content", res))
            }
            if (used >= most && !told) {
                told = true
                msgs.put(JSONObject().put("role", "user").put("content", "That was the last lookup. Now answer with the JSON only."))
            }
            return@repeat
        }
        ApiLog.add(
            "Recommendation review, round $which: ${model.name} wrote ${(done.reasoning.length + done.content.length) / 1000}k characters" +
                (if (done.tokens > 0) ", ${done.tokens} tokens" else "") + " in ${Tools.fmtDuration(secs.toLong())}" +
                (if (used > 0) " after $used lookups" else "") + (if (think) "" else " (without thinking)") +
                (if (done.finish == "length") ", stopped at its cap" else ""),
            "Models",
        )
        recsOf(done.content)?.let { return it }
        if (!think) throw MediaException("${model.name} didn't answer in the expected form")
        ApiLog.add("Recommendation review, round $which: no list came; asking again without thinking", "Models")
        think = false
        msgs.put(JSONObject().put("role", "assistant").put("content", done.content))
        msgs.put(JSONObject().put("role", "user").put("content", "Now answer with the JSON only."))
    }
    throw MediaException("${model.name} didn't answer in the expected form")
}

/** The model that reviews: the recommended careful chat model if it's on the Tiiny, else the biggest one that thinks. */
fun Recs.reviewer(models: List<ModelInfo>): ModelInfo? {
    val chats = models.filter { it.isChat }
    return first("chat")?.let { r -> chats.firstOrNull { it.id == r.id } }
        ?: chats.filter { it.thinks }.maxByOrNull { it.npuUsage ?: 0.0 }
        ?: chats.maxByOrNull { it.npuUsage ?: 0.0 }
}
