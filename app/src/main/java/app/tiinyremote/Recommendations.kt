package app.tiinyremote

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One recommended model for a task, and why, in a few words. */
data class Rec(val task: String, val id: String, val why: String)

/** The whole set: when it was made and by whom (the built-in one, or a model on the Tiiny that reviewed the Store). */
data class RecSet(val asOf: String, val by: String, val recs: List<Rec>)

/** A task recommendations are made for: its key, its name in the table, and what it means (for the model too). */
class RecTask(
    val key: String, val label: String, val what: String,
    /** Kept loaded in the background beside the main models (Settings → Always ready, the helper): NPU share comes first. */
    val kept: Boolean = false,
)

/**
 * Recommended models: which Store model is best for each task, shown as 👍 in the model menus and as a table
 * (Models → 👍). The built-in set comes from public benchmarks (as of 26 Nov 2026); "Update with the Tiiny's AI"
 * has the most capable chat model on the Tiiny read the Store list and decide anew, nothing from outside needed.
 */
object Recs {
    val TASKS = listOf(
        RecTask("chat", "Chat, careful", "general chat and reasoning: quality first, speed a close second"),
        RecTask("chatfast", "Chat, fast · code", "quick everyday chat and writing code: speed close behind quality; quality must stay close to the best"),
        RecTask("helper", "Fast helper (Test)", "a quick chat model loaded beside the main one: names chats, condenses pages and long chats, writes prompts. Rank: it must fit beside a main chat model (low NPU share, a pass-or-fail test), then speed (no thinking first, fast replies), then good enough at following instructions", kept = true),
        RecTask("image", "Create images", "text-to-image quality, text in images"),
        RecTask("edit", "Edit images", "changing a photo with words"),
        RecTask("pe_t2i", "Prompts for Qwen-Image", "rewriting image prompts for Qwen-Image (prompt enhancer)"),
        RecTask("pe_i2i", "Edit prompts for Qwen-Image", "rewriting edit instructions for Qwen-Image (prompt enhancer)"),
        RecTask("q_extend", "Extend the image", "outpainting over green borders"),
        RecTask("q_remove", "Remove an object", "removing a red-marked object"),
        RecTask("q_background", "Remove the background", "cutting out the subject"),
        RecTask("q_zoom", "Zoom into a part", "a close-up of a red-marked area"),
        RecTask("ocr", "Read text (OCR)", "text, tables and formulas from photos and documents", kept = true),
        RecTask("transcribe", "Speech to text", "dictation and transcription, many languages incl. German", kept = true),
        RecTask("meetings", "Who said what", "transcripts with speakers and times"),
        RecTask("speech", "Read aloud", "natural voices in many languages incl. German, voice cloning"),
        RecTask("speechfast", "Read aloud, tiny", "a very small voice model to keep loaded", kept = true),
        RecTask("song", "Songs", "full songs with vocals"),
        RecTask("loop", "Music loops", "short loops at a set tempo"),
        RecTask("mesh", "3D models", "a 3D model from one image"),
        RecTask("video", "Video", "short clips"),
        RecTask("embed", "Project search", "embedding for searching files by meaning", kept = true),
        RecTask("rerank", "Project search order", "reranking search results", kept = true),
    )

    /** Which tasks a tool's model menu shows recommendations for. */
    fun tasksFor(tool: String): List<String> = when (tool) {
        "chat", "describe", "translate" -> listOf("chat", "chatfast")
        "code" -> listOf("chatfast", "chat")
        "image" -> listOf("image")
        "edit" -> listOf("edit")
        "ocr" -> listOf("ocr")
        "transcribe" -> listOf("transcribe", "meetings")
        "speech" -> listOf("speech", "speechfast")
        "song" -> listOf("song")
        "loop" -> listOf("loop")
        "mesh" -> listOf("mesh")
        "video" -> listOf("video")
        "embed" -> listOf("embed")
        "rerank" -> listOf("rerank")
        else -> emptyList()
    }

    private val BUILT_IN = RecSet(
        "26 Nov 2026", "public benchmarks",
        listOf(
            Rec("chat", "Qwen/Qwen3.8-27B", "most capable (intelligence 52)"),
            Rec("chatfast", "Qwen/Qwen3.6-35B-A3B-Turbo", "about 3× faster, strong at code"),
            Rec("helper", "Qwen/Qwen3-4B-Instruct-2507", "no thinking: quickest replies"),
            Rec("helper", "Qwen/Qwen3.5-9B-Turbo", "better summaries, thinks first"),
            Rec("image", "Qwen/Qwen-Image-2.1", "best open image model here"),
            Rec("edit", "HiDream-ai/HiDream-O1-Image-Dev", "top open editor, 16% NPU"),
            Rec("edit", "Qwen/Qwen-Image-2.1", "edits too, text in images"),
            Rec("pe_t2i", "Qwen/Qwen-Image-2.1-PE-T2I", "made for Qwen-Image's prompts"),
            Rec("pe_i2i", "Qwen/Qwen-Image-2.1-PE-I2I", "made for Qwen-Image's edits"),
            Rec("q_extend", "fal/FLUX.2-klein-4B-Outpaint", "trained for exactly this"),
            Rec("q_remove", "fal/FLUX.2-klein-4B-Object-Remove", "trained for exactly this"),
            Rec("q_background", "fal/FLUX.2-klein-4B-Background-Remove", "trained for exactly this"),
            Rec("q_zoom", "fal/FLUX.2-klein-4B-Zoom", "trained for exactly this"),
            Rec("ocr", "zai-org/GLM-OCR", "tops document benchmarks, 4% NPU"),
            Rec("transcribe", "Qwen/Qwen3-ASR-1.7B", "most accurate open speech-to-text"),
            Rec("meetings", "OpenMOSS-Team/MOSS-Transcribe-Diarize", "speakers and times in one pass"),
            Rec("speech", "openbmb/VoxCPM2", "30 languages incl. German, cloning"),
            Rec("speechfast", "hexgrad/Kokoro-82M", "tiny and fast (English)"),
            Rec("song", "ACE-Step/AceStep-XL-Turbo", "beats Suno v5 on SongEval"),
            Rec("loop", "RoyalCities/Foundation-1", "loops at a set tempo, 5% NPU"),
            Rec("mesh", "Tencent/Hunyuan3d-2.1", "most detailed"),
            Rec("mesh", "microsoft/TRELLIS.2-4B", "faster, 6% NPU"),
            Rec("video", "lightx2v/MiniMax-H3-Turbo", "the Store's video model"),
            Rec("embed", "Qwen/Qwen3-Embedding-0.6B", "small and good, 1% NPU"),
            Rec("rerank", "Qwen/Qwen3-Reranker-0.6B", "small and good, 2% NPU"),
        ),
    )

    private val _set = MutableStateFlow(BUILT_IN)
    val set: StateFlow<RecSet> = _set
    private fun file(ctx: Context) = File(ctx.filesDir, "recommendations.json")

    fun load(ctx: Context) {
        runCatching { parse(JSONObject(file(ctx).readText())) }.getOrNull()?.let { _set.value = it.copy(recs = it.recs.filterNot { r -> uncensored(r.id) }) }
    }

    private fun parse(o: JSONObject): RecSet {
        val a = o.getJSONArray("recs")
        return RecSet(o.optString("as_of"), o.optString("by"), (0 until a.length()).map { a.getJSONObject(it) }.map { Rec(it.getString("task"), it.getString("id"), it.optString("why")) })
    }

    private fun save(ctx: Context, s: RecSet) {
        val a = JSONArray()
        s.recs.forEach { a.put(JSONObject().put("task", it.task).put("id", it.id).put("why", it.why)) }
        File(ctx.filesDir, "recommendations.json.tmp").also { it.writeText(JSONObject().put("as_of", s.asOf).put("by", s.by).put("recs", a).toString()) }
            .renameTo(file(ctx))
        _set.value = s
    }

    /** Back to the built-in set. */
    fun reset(ctx: Context) {
        file(ctx).delete()
        _set.value = BUILT_IN
    }

    fun forTasks(tasks: List<String>): List<Rec> = _set.value.recs.filter { it.task in tasks }.sortedBy { tasks.indexOf(it.task) }

    /** The recommended model for one task (the first), or null. */
    fun first(task: String): Rec? = _set.value.recs.firstOrNull { it.task == task }

    // ---------- made anew by the Tiiny's own AI ----------

    internal const val SYSTEM = "You advise which AI models to install on a small home AI computer (a Tiiny, 48 GB NPU memory). " +
        "You get its model store as a list (id · type · size in parameters · share of the NPU it needs · download size · " +
        "context · abilities · version date · description), the tasks, and often what was measured on this very Tiiny and what " +
        "benchmark numbers found on the web (model cards, the card of the model a fine-tune was made from, benchmark sites). For each task pick the best one or two models FROM THE LIST ONLY. " +
        "How to weigh: 1) Measurements from this Tiiny outrank everything else wherever a model was measured: they show how it " +
        "really runs here (a model measured weak or slow isn't recommended for that; one measured good is). 2) For models not " +
        "measured here, the benchmark numbers decide: compare like with like " +
        "(the same benchmark); numbers of the model a fine-tune was made from are a hint, not proof; where none were found, " +
        "judge by family, size and generation (newer usually beats older), and don't invent numbers. 3) Two kinds of task. Tasks marked KEPT " +
        "LOADED are for models that stay on the NPU in the background beside the main models, all day: there the NPU share " +
        "comes first (every percent is taken from the main models), then quality, then speed. But a model whose quality is poor " +
        "enough to be of no real use is skipped however small it is, and a model needing only 1–2 percentage points more that is " +
        "clearly better or faster beats the smallest (a small difference in share doesn't outweigh a clear difference in " +
        "quality or speed). Chat and code (chat, chatfast): quality first with speed a close second; where two models are of " +
        "comparable quality and one is clearly faster, give both: first the better one, second the faster one with a slight " +
        "quality cost (its why says so). All other tasks are normal use, one model at a time: quality first, speed second, and the NPU " +
        "share hardly matters (a large share is fine). Where a task states how to rank, follow it. The why names the deciding fact briefly, " +
        "with numbers where you have them (\"measured 8.6 quality, 22 tok/s\", \"GPQA 61 vs 55\"). Do not invent ids or numbers. " +
        "Answer with JSON only, no prose: {\"recs\":[{\"task\":\"<task key>\",\"id\":\"<exact id>\",\"why\":\"<at most 12 words>\"}]}"


    /** The store as lines for the model: short, one per model, the description cut. */
    private fun storeLines(store: List<StoreModel>): String = store.joinToString("\n") { m ->
        listOfNotNull(
            m.id, m.type, m.params.ifBlank { null }, m.npuUsage?.let { "${Math.round(it)}% NPU" },
            if (m.sizeBytes > 0) "%.1f GB".format(java.util.Locale.ROOT, m.sizeBytes / 1e9) else null,
            m.contextWindow?.let { "${it / 1024}k ctx" }, m.supported.joinToString(", ").ifBlank { null },
            m.versionLabel.ifBlank { null }, m.desc.replace('\n', ' ').take(220).ifBlank { null },
        ).joinToString(" · ")
    }

    /**
     * Has [model] (loaded already) review the Store and write the set anew. Thinks first (high effort); the answer is
     * checked: only ids in the Store and known tasks are kept, at most two per task; a task it skipped keeps its pick.
     * Returns a short summary of what changed.
     */
    /** The review's question: the tasks, the current picks, the Store and what was measured here. */
    fun userPrompt(store: String, measured: String, of: List<RecTask> = TASKS): String {
        val keys = of.map { it.key }.toSet()
        val tasks = of.joinToString("\n") { "${it.key}: ${it.label} (${it.what})" + if (it.kept) " — KEPT LOADED" else "" }
        val current = _set.value.recs.filter { it.task in keys }.joinToString("\n") { "${it.task}: ${it.id} (${it.why})" }
        return "Tasks:\n$tasks\n\nCurrent recommendations (keep a pick if nothing in the store is clearly better):\n$current\n\n" +
            store + (if (measured.isNotBlank()) "\n\n$measured" else "")
    }

    /**
     * The review in four rounds, each with only its tasks and the Store models of the kinds they need: in one go (105
     * models, 22 tasks) Qwen3.8 thought for over 20 minutes and the connection timed out before any list came.
     */
    internal val ROUNDS: List<Pair<List<String>, (StoreModel) -> Boolean>> = listOf(
        listOf("chat", "chatfast", "helper", "pe_t2i", "pe_i2i") to { m -> m.type in setOf("Text Generation", "Image-Text-to-Text") },
        listOf("image", "edit", "q_extend", "q_remove", "q_background", "q_zoom") to { m -> m.type == "Text-to-Image" },
        listOf("ocr", "transcribe", "meetings", "speech", "speechfast") to { m -> m.type in setOf("Image-to-Text", "ASR", "Text-to-Speech") },
        listOf("song", "loop", "mesh", "video", "embed", "rerank") to { m ->
            m.type in setOf("Music Generation", "Image-to-3D", "Text-to-Video", "Text Embedding", "Text Reranking")
        },
    )

    /** One round of the review: its task keys, a label, and the question (the Store models of the kinds it needs). */
    data class Round(val keys: List<String>, val label: String, val prompt: String, val research: List<StoreModel> = emptyList())

    /** Put before the web's findings in a round's question. */
    const val RESEARCH_HEAD = "Benchmark numbers found (from each model's Hugging Face card, or from the card of the model it was made " +
        "from, then benchmark sites; \"no benchmark numbers found\" means the web has none: judge such a model by its family, " +
        "size and your measurements; for models measured on this Tiiny, the measurements above outrank these):"

    /** Models whose safety training was taken out on purpose: never recommended. */
    fun uncensored(id: String) = UNCENSORED.containsMatchIn(id)
    private val UNCENSORED = Regex("(?i)abliterat|heretic|uncensor")

    /**
     * The models of a round worth looking up on the web: the current picks for its tasks, those measured here, then the
     * newest (by version date); at most [most].
     */
    fun candidates(part: List<StoreModel>, keys: List<String>, measured: Set<String>, most: Int): List<StoreModel> {
        val picks = _set.value.recs.filter { it.task in keys }.map { it.id }.toSet()
        return part.sortedWith(compareBy<StoreModel>(
            { if (it.id in picks) 0 else if (it.id.substringAfterLast('/') in measured) 1 else 2 },
            { -(it.versionLabel.filter(Char::isDigit).toLongOrNull() ?: 0L) },
        )).take(most)
    }

    /** Characters of findings per model looked up. */
    const val RESEARCH_PER_MODEL = 1500

    /** Benchmark names only (a generic "score" or "benchmark" let a card's prose through as a finding). */
    private val BENCH = Regex(
        "(?i)\\b(?:mmlu(?:-pro|-redux)?|gpqa|livebench|aime\\s?\\d*|math-?500|swe-?bench|humaneval\\+?|mbpp|livecodebench|ifeval|" +
            "arena[- ]?hard|elo|mt-?bench|bbh|hle|humanity.s last exam|tau2?-?bench|bfcl|aider|simpleqa|musr|" +
            "wer|cer|utmos|mos|fid|geneval|dpg(?:-bench)?|hpsv?\\d|clip ?score|docvqa|chartqa|ocrbench|olmocr|omnidocbench|mmmu|" +
            "mathvista|ai2d|mteb|beir|ndcg|seed-?tts|librispeech|fleurs|t2i|genai-?bench|vbench|intelligence index)(?![a-z])",
    )
    private val NUMBER = Regex("(?<![\\w.])\\d{1,3}(?:[.,]\\d+)?\\s?%?(?![\\w.])")
    /** Sites that measure models themselves; not GitHub, Reddit, YouTube or spec-sheet copies. */
    private val BENCH_SITES = listOf(
        "artificialanalysis.ai", "lmarena.ai", "livebench.ai", "llm-stats.com", "epoch.ai", "swebench.com", "aider.chat",
        "scale.com", "paperswithcode.com", "arxiv.org", "openlm.ai", "vellum.ai", "lmsys.org",
        "huggingface.co/spaces/open-llm-leaderboard", "huggingface.co/papers",
    )

    /**
     * A card's benchmark tables: the header row, then rows with numbers that name a benchmark ("| GPQA | 71.2 |") or,
     * in a table whose header names the benchmarks ("| Model | WER | SIM |"), name this model ([want]) or are one of
     * its first 6; "- GPQA: 71.2" lines too (the NAS agent 2.6.2 does the same).
     */
    internal fun cardRows(card: String, want: Regex? = null): List<String> {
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
    internal fun namePattern(id: String) = Regex(
        Regex.escape(id.substringAfterLast('/').replace(Regex("(?i)-turbo$"), "")).replace("-", "\\E[- ]?\\Q"), RegexOption.IGNORE_CASE,
    )

    /**
     * Benchmark numbers for [models], from where they're reliable (the NAS agent 2.6.1 does the same):
     * the results its authors entered as data, then its card's benchmark rows, for the model itself or, for a
     * fine-tune or quantization, the model it was made from (labelled so); only then sentences with the model, a
     * benchmark and a number from benchmark sites; else "no benchmark numbers found", said plainly.
     */
    fun research(settings: AppSettings, models: List<StoreModel>, p: Progress?): String {
        val info = HashMap<String, JSONObject?>()
        fun hf(id: String) = info.getOrPut(id) {
            runCatching { JSONObject(WebSearch.raw("https://huggingface.co/api/models/$id", 200_000)) }.getOrNull()
        }
        fun card(id: String) = runCatching { WebSearch.raw("https://huggingface.co/$id/raw/main/README.md", 400_000) }.getOrDefault("")
        fun lineage(id: String): List<Pair<String, Boolean>> {
            val out = ArrayList<Pair<String, Boolean>>()
            var cur = listOf(id, id.replace(Regex("(?i)-turbo$"), "")).distinct().firstOrNull { hf(it) != null }
            var base = false
            while (cur != null && out.size < 3 && out.none { it.first == cur }) {
                out.add(cur to base)
                val b = hf(cur)?.optJSONObject("cardData")?.opt("base_model")
                val next = (b as? String) ?: (b as? org.json.JSONArray)?.optString(0)
                cur = next?.takeIf { it.isNotBlank() && hf(it) != null }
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
                .filter { h -> BENCH_SITES.any { it in h.url.substringAfter("://") } }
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
        val list = models.filterNot { uncensored(it.id) }
        for ((n, m) in list.withIndex()) {
            if (p?.cancelled() == true) break
            p?.update("Looking up ${m.name} on the web (${n + 1} of ${list.size})", null)
            var part = ArrayList<String>()
            for ((src, base) in lineage(m.id)) {
                val got = evals(hf(src))
                val rows = cardRows(card(src), namePattern(src))
                val label = if (base) "model card of $src (the model it was made from)" else "its model card"
                if (got.isNotEmpty()) part.add("$label, results as data: " + got.joinToString(", "))
                if (rows.isNotEmpty()) part.add("$label, benchmark table: " + rows.joinToString(" / "))
                if (got.isNotEmpty() || rows.isNotEmpty()) break
            }
            if (part.isEmpty()) part = ArrayList(sites(m.name.replace(Regex("(?i)-turbo$"), "")).ifEmpty {
                listOf("no benchmark numbers found (model card, the model it was made from and benchmark sites checked)")
            })
            if (out.isNotEmpty()) out.append('\n')
            out.append(("${m.id}:\n  " + part.joinToString("\n  ")).take(RESEARCH_PER_MODEL))
        }
        return out.toString()
    }

    // ---------- what the web said, kept with the picks (shown in a pick's details) ----------

    private fun webFile(ctx: Context) = File(ctx.filesDir, "recommendations-web.json")

    /** The findings of a review, per model id ("id:" then its indented lines), kept for the details window. */
    fun keepFindings(ctx: Context, texts: List<String>) {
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
    fun findingsOf(ctx: Context, id: String): String? =
        runCatching { JSONObject(webFile(ctx).readText()).optString(id).ifBlank { null } }.getOrNull()

    /** The review's rounds for [store]; what was measured here (chat models) goes only in the first. */
    fun rounds(store: List<StoreModel>, measured: String, measuredNames: Set<String> = emptySet()): List<Round> = ROUNDS.withIndex().mapNotNull { (n, round) ->
        val (keys, fits) = round
        val tasks = TASKS.filter { it.key in keys }
        // Models made to drop their safety training (abliterated, heretic, uncensored) aren't candidates: you can still
        // test and pick them by hand.
        val part = store.filter(fits).filterNot { uncensored(it.id) }
        if (part.isEmpty()) null
        else Round(keys, tasks.joinToString(", ") { it.label },
            userPrompt("Store (${part.size} models of these kinds):\n${storeLines(part)}", if (n == 0) measured else "", tasks),
            // Chat models are the most and the most measured: more of them looked up.
            candidates(part, keys, measuredNames, if (n == 0) 14 else 8))
    }

    fun update(ctx: Context, c: DeviceClient, model: ModelInfo, store: List<StoreModel>, p: Progress, measured: String = "",
               measuredNames: Set<String> = emptySet(), settings: AppSettings? = null): String {
        ApiLog.add("Recommendation review started: ${model.name} reviews ${store.size} Store models for ${TASKS.size} tasks, in ${ROUNDS.size} rounds", "Models")
        val mode = Tools.thinkingMode(c, model.id)
        val rs = rounds(store, measured, measuredNames)
        val allFound = ArrayList<String>()
        val answers = rs.withIndex().map { (n, r) ->
            if (p.cancelled()) throw MediaException("Stopped")
            // The web's findings on the round's candidates, before the question.
            val found = if (settings == null) "" else research(settings, r.research, p).also { allFound.add(it) }
            val prompt = if (found.isBlank()) r.prompt else r.prompt + "\n\n" + RESEARCH_HEAD + "\n" + found
            try {
                Work.labelled("Reviewing the recommended models (${n + 1} of ${rs.size}: ${r.label})") {
                    round(c, model, mode, prompt, "${n + 1} of ${rs.size}", p)
                }
            } catch (e: MediaException) {
                if (p.cancelled()) throw e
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
    fun apply(ctx: Context, by: String, rs: List<Round>, answers: List<JSONArray?>, ids: Set<String>): String {
        val got = LinkedHashMap<String, List<Rec>>()
        rs.zip(answers).forEach { (r, arr) ->
            arr ?: return@forEach
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .map { Rec(it.optString("task"), it.optString("id"), it.optString("why").take(100)) }
                .filter { it.task in r.keys && it.id in ids && !uncensored(it.id) }
                .groupBy { it.task }.forEach { (t, l) -> got[t] = l.distinctBy { it.id }.take(2) }
        }
        // Every list empty (nothing better found) isn't a failure; no list at all is.
        if (got.isEmpty() && answers.none { it != null && it.length() == 0 }) throw MediaException("$by named no model from the Store. Try again, or with another model.")
        val old = _set.value.recs.groupBy { it.task }
        val merged = TASKS.flatMap { t -> got[t.key] ?: old[t.key].orEmpty() }
        val changed = TASKS.filter { t -> got[t.key]?.map { it.id } != null && got[t.key]!!.map { it.id } != old[t.key].orEmpty().map { it.id } }
        val date = java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ENGLISH))
        save(ctx, RecSet(date, by, merged))
        val summary = if (changed.isEmpty()) "No changes: the picks still stand." else "Changed: " + changed.joinToString("; ") { t ->
            t.label + " → " + got[t.key]!!.joinToString(", ") { it.id.substringAfterLast('/') }
        }
        ApiLog.add("Recommendations reviewed by $by (${got.size} of ${TASKS.size} tasks answered). $summary", "Models")
        return summary
    }

    /**
     * The list in an answer: its JSON object's "recs" (thinking left out); null if there's none. An object without
     * "recs" ("{}", as a review answered when it found nothing better) is an empty list: the picks stay.
     */
    fun recsOf(raw: String): JSONArray? {
        val text = raw.withoutThinking()
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start !in 0 until end) return null
        val o = runCatching { JSONObject(text.substring(start, end + 1)) }.getOrNull() ?: return null
        return o.optJSONArray("recs") ?: if (o.length() == 0) JSONArray() else null
    }

    /** The review on the NAS, for 👍: queued, then what came of it (the queue line shows it running meanwhile). */
    val nasNote = MutableStateFlow<String?>(null)

    // ---------- on the NAS (🌙 Tonight): the rounds sent, the answers read when the job comes back ----------

    private fun pending(ctx: Context) = File(ctx.filesDir, "recommendations-pending.json")

    /** Sent to the NAS: the rounds and the Store's ids are kept, to read the answers by when they come back. */
    fun sent(ctx: Context, rs: List<Round>, ids: Set<String>) {
        val a = JSONArray()
        rs.forEach { r -> a.put(JSONObject().put("keys", JSONArray(r.keys)).put("label", r.label)) }
        pending(ctx).writeText(JSONObject().put("rounds", a).put("ids", JSONArray(ids.toList())).toString())
    }

    /** The NAS's answers ("texts", one per round) into the set. */
    fun fromNas(ctx: Context, by: String, texts: JSONArray?, research: JSONArray? = null): String {
        research?.let { a -> keepFindings(ctx, (0 until a.length()).map { a.optString(it) }) }
        val p = runCatching { JSONObject(pending(ctx).readText()) }.getOrNull()
            ?: throw MediaException("The review came back, but the app no longer knows what it asked; nothing changed.")
        val ra = p.getJSONArray("rounds")
        val rs = (0 until ra.length()).map { ra.getJSONObject(it) }.map { o ->
            Round((0 until o.getJSONArray("keys").length()).map { o.getJSONArray("keys").getString(it) }, o.optString("label"), "")
        }
        val ids = p.getJSONArray("ids").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
        val answers = rs.indices.map { i -> texts?.optString(i).orEmpty().let { if (it.isBlank()) null else recsOf(it) } }
        rs.zip(answers).forEachIndexed { i, (r, a) -> if (a == null) ApiLog.add("Recommendation review on the NAS, round ${i + 1} (${r.label}): no list; those picks stay", "Models", isProblem = true) }
        return apply(ctx, by, rs, answers, ids).also { pending(ctx).delete(); nasNote.value = "🌙 Done on the NAS: $it" }
    }

    /**
     * One round: thinks first (high effort); streamed, so a long think keeps the line busy. No list (it thought until
     * its cap), or the line lost (a long silence): asked once more without thinking, which writes the list at once.
     */
    private fun round(c: DeviceClient, model: ModelInfo, mode: String, user: String, which: String, p: Progress): JSONArray {
        fun body(think: Boolean) = JSONObject().put("model", model.id).put("max_tokens", 8000).put("stream", true)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", SYSTEM))
                .put(JSONObject().put("role", "user").put("content", user)))
            .also { b ->
                Tools.thinking(b, mode, think, effort = "high")
            }
        var thought = 0
        var lastShown = 0L
        fun ask(think: Boolean): DeviceClient.Completion = c.streamChat(body(think), { content, reasoning ->
            thought += content.length + reasoning.length
            val now = System.currentTimeMillis()
            if (now - lastShown > 1500) {
                lastShown = now
                p.update("${model.name}, round $which: " + if (think) "thinking it over (${thought / 1000}k characters)" else "writing the list", null)
            }
        }, { p.cancelled() })
        val t0 = System.nanoTime()
        val first = try {
            ask(true).also { if (!it.ended) throw java.io.IOException("the answer stopped before its end") }
        } catch (e: Exception) {
            if (p.cancelled()) throw MediaException("Stopped")
            ApiLog.add("Recommendation review, round $which: ${e.message}; asking again without thinking", "Models")
            null
        }
        val secs = (System.nanoTime() - t0) / 1_000_000_000L
        if (first != null) ApiLog.add(
            "Recommendation review, round $which: ${model.name} thought ${(first.reasoning.length + first.content.length) / 1000}k characters" +
                (if (first.tokens > 0) ", ${first.tokens} tokens" else "") + " in ${secs / 60} min ${secs % 60} s" +
                (if (first.finish == "length") ", stopped at the cap (8000 tokens)" else ""),
            "Models",
        )
        first?.let { recsOf(it.content) }?.let { return it }
        if (first != null) ApiLog.add("Recommendation review, round $which: no list came; asking again without thinking", "Models")
        thought = 0
        val again = ask(false)
        if (p.cancelled()) throw MediaException("Stopped")
        return recsOf(again.content) ?: throw MediaException("${model.name} didn't answer in the expected form")
    }

    /** The model that reviews: the recommended careful chat model if it's on the Tiiny, else the biggest one that thinks. */
    fun reviewer(models: List<ModelInfo>): ModelInfo? {
        val chats = models.filter { it.isChat }
        return first("chat")?.let { r -> chats.firstOrNull { it.id == r.id } }
            ?: chats.filter { it.thinks }.maxByOrNull { it.npuUsage ?: 0.0 }
            ?: chats.maxByOrNull { it.npuUsage ?: 0.0 }
    }
}
