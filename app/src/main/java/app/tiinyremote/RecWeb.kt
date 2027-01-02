package app.tiinyremote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// What the web says of the candidates: benchmark pages and model cards.

/**
 * Per task with benchmarks, one search like "OmniDocBench GLM-OCR Unlimited-OCR PP-OCRv6-Medium": its two first
 * benchmarks and its three likeliest candidates (current picks, measured, newest). Such searches find the
 * leaderboards and papers that compare several of them, which per-model searches miss. At most 4 per round.
 */
internal fun Recs.compareQueries(tasks: List<RecTask>, part: List<StoreModel>, keys: List<String>, measured: Set<String>): List<Pair<String, List<String>>> {
    val names = candidates(part, keys, measured, 14).map { shortName(it.id) }.distinct()
    return tasks.filter { it.bench.isNotBlank() }.map { t ->
        val top = candidates(part, listOf(t.key), measured, 3).map { shortName(it.id) }
        t.bench.split(',').take(2).joinToString(" ") { it.trim().substringBefore(" (") } + " " + top.joinToString(" ") to names
    }.distinctBy { it.first }.take(5) // 5 since 5.8.126: Scientific work came in; the four before it keep their search
}

/** "Qwen/Qwen3.6-35B-A3B-Turbo" → "Qwen3.6-35B-A3B": the name leaderboards use. */
internal fun Recs.shortName(id: String) = id.substringAfterLast('/').replace(Regex("(?i)-turbo$"), "")

/**
 * The models of a round worth looking up on the web: the current picks for its tasks, those measured here, then the
 * newest (by version date); at most [most].
 */
fun Recs.candidates(part: List<StoreModel>, keys: List<String>, measured: Set<String>, most: Int): List<StoreModel> {
    val picks = _base.value.recs.filter { it.task in keys }.map { it.id }.toSet()
    return part.sortedWith(compareBy<StoreModel>(
        { if (it.id in picks) 0 else if (it.id.substringAfterLast('/') in measured) 1 else 2 },
        { -(it.versionLabel.filter(Char::isDigit).toLongOrNull() ?: 0L) },
    )).take(most)
}

/** Benchmark names only (a generic "score" or "benchmark" let a card's prose through as a finding). */
internal val BENCH = Regex(
    "(?i)\\b(?:mmlu(?:-pro|-redux)?|gpqa|livebench|aime\\s?\\d*|math-?500|swe-?bench|humaneval\\+?|mbpp|livecodebench|ifeval|" +
        "arena[- ]?hard|elo|mt-?bench|bbh|hle|humanity.s last exam|tau2?-?bench|bfcl|aider|simpleqa|musr|" +
        "scicode|scienceagentbench|lab-?bench|chembench|" +
        "wer|cer|utmos|mos|fid|geneval|dpg(?:-bench)?|hpsv?\\d|clip ?score|docvqa|chartqa|ocrbench|olmocr|omnidocbench|mmmu|" +
        "mathvista|ai2d|mteb|mmteb|rteb|beir|ndcg|seed-?tts|librispeech|fleurs|common ?voice|t2i|genai-?bench|vbench|" +
        "intelligence index|terminal-?bench|video-?mme|omniscience|songeval|songbench|mulan|sim|gedit|imgedit|rtfx|" +
        "cpcer|cpwer|diarization error rate|aishell|tokens?/s|tok/s)(?![a-z])",
)
internal val NUMBER = Regex("(?<![\\w.])\\d{1,3}(?:[.,]\\d+)?\\s?%?(?![\\w.])")
/** Sites that measure models themselves; not GitHub, Reddit, YouTube or spec-sheet copies. */
private val BENCH_SITES = listOf(
    "artificialanalysis.ai", "lmarena.ai", "livebench.ai", "llm-stats.com", "epoch.ai", "swebench.com", "aider.chat",
    "scale.com", "paperswithcode.com", "arxiv.org", "openlm.ai", "vellum.ai", "lmsys.org",
    "huggingface.co/spaces/open-llm-leaderboard", "huggingface.co/papers",
)
/** For comparisons also arena.ai and Hugging Face (leaderboard spaces, model cards that compare). */
private val COMPARE_SITES = BENCH_SITES + listOf("arena.ai", "huggingface.co", "opendatalab.com")

/**
 * Is [url] on one of [sites]? A plain domain matches itself and its subdomains ("x.com" isn't "box.com"); an entry
 * with a path ("huggingface.co/papers") matches addresses starting with it.
 */
internal fun Recs.onSite(url: String, sites: List<String>): Boolean {
    val u = runCatching { java.net.URL(url) }.getOrNull() ?: return false
    val host = u.host.lowercase().removePrefix("www.")
    return sites.any { d -> if ('/' in d) (host + u.path).startsWith(d) else host == d || host.endsWith(".$d") }
}

/** A Hugging Face id as it may be asked for or followed: "maker/name", nothing else. */
internal val HF_ID = Regex("[A-Za-z0-9][\\w.-]*/[A-Za-z0-9][\\w.-]*")

/**
 * Comparisons for one round: per query, sentences from leaderboard or paper pages (and their search snippets) that
 * name one of the round's candidates and hold a number. "site: sentence", at most 6 per query, 4000 characters.
 */
fun Recs.compare(settings: AppSettings, queries: List<Pair<String, List<String>>>, p: Progress?): String {
    val out = LinkedHashSet<String>()
    for ((q, names) in queries) {
        if (p?.cancelled() == true) break
        p?.update("Looking for comparisons: $q", null)
        val want = names.map { namePattern(it) }
        val hits = runCatching { WebSearch.search(settings, q, 10).hits }.getOrDefault(emptyList())
            .filter { h -> onSite(h.url, COMPARE_SITES) }
        var n = 0
        for (h in hits.take(3)) {
            val host = runCatching { java.net.URL(h.url).host.removePrefix("www.") }.getOrNull() ?: ""
            val text = h.snippet + "  " + runCatching { WebSearch.read(h.url, 200_000) }.getOrDefault("")
            for (sent in text.split(Regex("(?<=[.!?])\\s+|\\s{2,}"))) {
                val t = sent.trim()
                if (t.length in 20..300 && NUMBER.containsMatchIn(t) && want.any { it.containsMatchIn(t) } &&
                    (BENCH.containsMatchIn(t) || Regex("(?i)rank|score|elo|leaderboard").containsMatchIn(t)) && out.add("$host: $t")
                ) n++
                if (n >= 6) break
            }
            if (n >= 6) break
        }
    }
    return out.joinToString("\n").take(4000)
}

/**
 * A card's benchmark tables: the header row, then rows with numbers that name a benchmark ("| GPQA | 71.2 |") or,
 * in a table whose header names the benchmarks ("| Model | WER | SIM |"), name this model ([want]) or are one of
 * its first 6; "- GPQA: 71.2" lines too (the NAS agent 2.6.2 does the same).
 */
internal fun Recs.cardRows(card: String, want: Regex? = null): List<String> {
    val out = ArrayList<String>()
    var header: String? = null
    var benchCols = false
    var kept = 0
    for (line in card.replace(Regex("(?s)\\A---.*?\\n---\\s*\\n"), "").lines()) {
        val l = line.trim()
        if (l.startsWith("|")) {
            val cells = l.trim('|').split('|').map { it.trim(' ', '*', '`') }
            if (cells.all { it.isEmpty() || Regex(":?-{2,}:?").matches(it) }) continue
            val row = cells.joinToString(" | ")
            if (header == null) {
                header = row; kept = 0
                benchCols = BENCH.containsMatchIn(row)
                if (benchCols && NUMBER.containsMatchIn(row)) out.add(row)
                continue
            }
            if (!NUMBER.containsMatchIn(row)) continue
            if (BENCH.containsMatchIn(row) || (benchCols && (want?.containsMatchIn(row) == true || kept < 6))) {
                if (header !in out) out.add(header)
                out.add(row); kept++
            }
        } else {
            header = null
            if (Regex("^[-*•]\\s").containsMatchIn(l) && BENCH.containsMatchIn(l) && NUMBER.containsMatchIn(l) && l.length < 200) {
                out.add(l.trimStart('-', '*', '•', ' '))
            }
        }
    }
    return out
}

/** The model's short name as tables and pages write it ("Arete-27B" also "Arete 27B"). */
internal fun Recs.namePattern(id: String) = Regex(
    Regex.escape(id.substringAfterLast('/').replace(Regex("(?i)-turbo$"), "")).replace("-", "\\E[- ]?\\Q"), RegexOption.IGNORE_CASE,
)

/**
 * Benchmark numbers for [models], from where they're reliable (the NAS agent 2.6.1 does the same):
 * the results its authors entered as data, then its card's benchmark rows, for the model itself or, for a
 * fine-tune or quantization, the model it was made from (labelled so); only then sentences with the model, a
 * benchmark and a number from benchmark sites; else "no benchmark numbers found", said plainly.
 */
fun Recs.research(settings: AppSettings, models: List<StoreModel>, p: Progress?): String =
    researchIds(settings, models.map { it.id to it.name }, p)

/** [research] by (id, name): also for a lookup the review asks for by id. */
fun Recs.researchIds(settings: AppSettings, models: List<Pair<String, String>>, p: Progress?): String {
    val info = HashMap<String, JSONObject?>()
    fun hf(id: String) = info.getOrPut(id) {
        runCatching { JSONObject(WebSearch.raw("https://huggingface.co/api/models/$id", 200_000)) }.getOrNull()
    }
    fun card(id: String) = runCatching { WebSearch.raw("https://huggingface.co/$id/raw/main/README.md", 400_000) }.getOrDefault("")
    fun lineage(id: String): List<Pair<String, Boolean>> {
        val out = ArrayList<Pair<String, Boolean>>()
        if (!HF_ID.matches(id)) return out
        var cur = listOf(id, id.replace(Regex("(?i)-turbo$"), "")).distinct().firstOrNull { hf(it) != null }
        var base = false
        while (cur != null && out.size < 3 && out.none { it.first == cur }) {
            out.add(cur to base)
            val b = hf(cur)?.optJSONObject("cardData")?.opt("base_model")
            val next = (b as? String) ?: (b as? org.json.JSONArray)?.optString(0)
            // The base comes from a card anyone can write: only a well-formed id is followed.
            cur = next?.takeIf { HF_ID.matches(it) && hf(it) != null }
            base = true
        }
        return out
    }
    fun evals(o: JSONObject?): List<String> {
        val out = ArrayList<String>()
        val idx = o?.optJSONObject("cardData")?.optJSONArray("model-index") ?: return out
        for (i in 0 until idx.length()) {
            val res = idx.optJSONObject(i)?.optJSONArray("results") ?: continue
            for (k in 0 until res.length()) {
                val r = res.optJSONObject(k) ?: continue
                val ds = r.optJSONObject("dataset")?.let { it.optString("name").ifBlank { it.optString("type") } }.orEmpty()
                val ms = r.optJSONArray("metrics") ?: continue
                for (q in 0 until ms.length()) {
                    val v = ms.optJSONObject(q)?.opt("value") as? Number ?: continue
                    if (ds.isNotBlank()) out.add("$ds ${Math.round(v.toDouble() * 100) / 100.0}")
                }
            }
        }
        return out.take(16)
    }
    fun sites(short: String): List<String> {
        val want = namePattern(short)
        val hits = runCatching { WebSearch.search(settings, "\"$short\" benchmark", 10).hits }.getOrDefault(emptyList())
            .filter { h -> onSite(h.url, BENCH_SITES) }
        val out = ArrayList<String>()
        for (h in hits.take(3)) {
            val text = runCatching { WebSearch.read(h.url, 200_000) }.getOrDefault(h.snippet)
            for (sent in text.split(Regex("(?<=[.!?])\\s+|\\s{2,}"))) {
                if (want.containsMatchIn(sent) && BENCH.containsMatchIn(sent) && NUMBER.containsMatchIn(sent) && sent.length < 400) {
                    out.add((runCatching { java.net.URL(h.url).host }.getOrNull() ?: "") + ": " + sent.trim())
                    if (out.size >= 4) return out
                }
            }
        }
        return out
    }
    val out = StringBuilder()
    val list = models
    for ((n, m) in list.withIndex()) {
        if (p?.cancelled() == true) break
        p?.update("Looking up ${m.second} on the web (${n + 1} of ${list.size})", null)
        var part = ArrayList<String>()
        for ((src, base) in lineage(m.first)) {
            val got = evals(hf(src))
            val rows = cardRows(card(src), namePattern(src))
            val label = if (base) "model card of $src (the model it was made from)" else "its model card"
            if (got.isNotEmpty()) part.add("$label, results as data: " + got.joinToString(", "))
            if (rows.isNotEmpty()) part.add("$label, benchmark table: " + rows.joinToString(" / "))
            if (got.isNotEmpty() || rows.isNotEmpty()) break
        }
        if (part.isEmpty()) part = ArrayList(sites(m.second.replace(Regex("(?i)-turbo$"), "")).ifEmpty {
            listOf("no benchmark numbers found (model card, the model it was made from and benchmark sites checked)")
        })
        if (out.isNotEmpty()) out.append('\n')
        out.append(("${m.first}:\n  " + part.joinToString("\n  ")).take(RESEARCH_PER_MODEL))
    }
    return out.toString()
}

// ---------- what the web said, kept with the picks (shown in a pick's details) ----------

private fun Recs.webFile(ctx: Context) = File(ctx.filesDir, "recommendations-web.json")

/** The findings of a review, per model id ("id:" then its indented lines), kept for the details window. */
fun Recs.keepFindings(ctx: Context, texts: List<String>) {
    val o = JSONObject()
    for (t in texts) {
        var id: String? = null
        val lines = ArrayList<String>()
        fun flush() { id?.let { if (lines.isNotEmpty()) o.put(it, lines.joinToString("\n")) }; lines.clear() }
        for (l in t.lines()) {
            if (l.isNotBlank() && !l.startsWith(" ") && l.endsWith(":")) { flush(); id = l.removeSuffix(":") }
            else if (l.isNotBlank()) lines.add(l.trim())
        }
        flush()
    }
    if (o.length() > 0) runCatching { webFile(ctx).writeText(o.toString()) }
}

/** What the web said about [id] in the last review that looked it up; null if nothing. */
fun Recs.findingsOf(ctx: Context, id: String): String? =
    runCatching { JSONObject(webFile(ctx).readText()).optString(id).ifBlank { null } }.getOrNull()
