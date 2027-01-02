package app.tiinyremote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Something to make tonight: the kind of job, its title, and what the NAS agent needs for it. */
data class NightJob(val kind: String, val title: String, val spec: JSONObject)

/**
 * The phone's side of the NAS agent's jobs (agent 2.0): tests run on the NAS now or tonight, and things made in the
 * night shift. Sends them, follows them, and brings finished ones into the app (tests into Statistics, files into
 * the Gallery, NPU faults into the fault log), then has the NAS delete its copy.
 */
object NightShift {
    fun connectors(ctx: Context) = AutoStore(ctx).connectors()

    /** The NAS agent is set up (whether it answers is seen when a job is sent). */
    fun ready(ctx: Context) = connectors(ctx).nasReady

    /** Things can wait for the night: the night shift is on and the NAS agent set up. */
    fun tonight(ctx: Context, s: AppSettings) = s.nightShift && ready(ctx)

    /** The night shift's hours include this hour: a job for tonight starts as soon as the Tiiny is free. */
    fun openNow(s: AppSettings): Boolean {
        val h = java.time.LocalTime.now().hour
        return s.nightShift && if (s.nightFrom <= s.nightTo) h >= s.nightFrom && h < s.nightTo else h >= s.nightFrom || h < s.nightTo
    }

    /** What to say after something went into tonight's queue: when it comes, and that the night shift may be on now. */
    fun queuedText(ctx: Context, what: String, comes: String, always: String = ""): String =
        queuedText(what, comes, always, openNow(Store(ctx).load()))

    /**
     * [comes]: when it is there, said only while the night shift's hours are still ahead. [always] (5.8.125): what
     * happens with the outcome, said either way (the review's "Their changes are put to you" was dropped whenever the
     * night shift was on already, 27 Dec 2026).
     */
    internal fun queuedText(what: String, comes: String, always: String, open: Boolean): String =
        listOf("🌙 Added to tonight's queue on the NAS: $what.",
            if (open) "The night shift is on right now, so it starts as soon as the Tiiny is free (not while you use it)." else comes,
            always).filter { it.isNotBlank() }.joinToString(" ")

    /** The agent version a job needs: what an older one doesn't know fails there (the review failed with KeyError: 'prompt' on 2.5.10). */
    private fun needs(kind: String, spec: JSONObject): String? = when {
        kind == "chat" && spec.has("rounds") -> "2.6.4" // looks things up mid-round
        kind == "temperature" -> "2.9.9"
        kind == "memory" -> "2.9.31"
        kind == "reuse" -> "2.9.32"
        kind == "translate" -> "2.9.38" // the fixed seed (5.8.97)
        kind == "decision" -> "2.9.48" // the two further sets (5.8.116), their missed ones (5.8.117), the wording trial (5.8.118)
        // A task with an image (5.8.101): an older agent would ask it without the image, and of models that don't see any.
        kind == "quality" && spec.optJSONArray("tasks")?.let { a -> (0 until a.length()).any { a.optJSONObject(it)?.has("image") == true } } == true -> "2.9.40"
        kind == "quality" && spec.has("think_room") -> "2.7.9" // twice the room from the start (Gaps' "more room")
        kind == "quality" && spec.optJSONArray("models")?.length() == 0 -> "2.5.9" // grade-only: the grader's own answers
        else -> null
    }

    /**
     * A job as the log names it (5.9.4): its number, as the agent's log has it, and its kind. The title of a question or
     * of something made begins with your words, so it stays on the screen; a test's title is the app's own.
     */
    fun inLog(j: NasAgent.NasJob): String = "Job ${j.id} (${if (yours(j)) j.kind else j.title.ifBlank { j.kind }})"

    private fun yours(j: NasAgent.NasJob) = j.kind in MADE && !isFresh(j.title) && !isRecs(j.title)

    /** What came of a job, for the log: [text] without the title that holds your words. */
    internal fun textInLog(j: NasAgent.NasJob, text: String): String = if (yours(j) && j.title.isNotBlank()) text.replace(j.title, inLog(j)) else text

    /** Sends a job; blocking. */
    fun submit(ctx: Context, kind: String, whenToRun: String, title: String, spec: JSONObject): NasAgent.NasJob {
        val c = connectors(ctx)
        // Asked before sending, so a job an older agent can't do isn't queued to fail at night.
        needs(kind, spec)?.let { min ->
            val v = NasAgent.version(c)
            if (v.isNotBlank() && NasAgent.older(v, min)) throw MediaException("This needs NAS agent $min or newer; it's $v. " + NasAgent.updateHow)
        }
        val sent = try {
            NasAgent.addJob(c, kind, whenToRun, title, spec, about(kind, spec))
        } catch (e: Exception) {
            // The answer may be what got lost, not the request (5.8.30, for tests run now since 5.8.29): if the NAS
            // has this very job waiting or running, that's the one; sending again would queue it twice.
            runCatching { NasAgent.jobs(c, log = false) }.getOrNull()
                ?.filter { it.kind == kind && it.title == title && it.active && it.whenToRun == whenToRun }?.maxByOrNull { it.created }
                ?.also { ApiLog.add("NAS agent: the NAS didn't answer the sending of a job, but it has it: ${inLog(it)}, not sent again", "Automate") }
                ?: throw e
        }
        return sent.also {
            val (key, units) = JobTime.units(kind, spec)
            JobTime.sent(ctx, it.id, key, units, TestTime.ofSpec(ctx, kind, spec))
            // "For tonight" only when it waits for it (5.8.45: it said so in the night shift's own hours, where the job starts at once).
            val said = when {
                whenToRun != "night" -> "to run now"
                openNow(Store(ctx).load()) -> "for the night shift, whose hours are on now: it starts when the Tiiny is free"
                else -> "for tonight"
            }
            ApiLog.add("NAS agent: ${inLog(it)} sent ($said)", "Automate")
        }
    }

    /**
     * What a job will do, in words, from what's sent (shown when its queue entry is tapped): for a test which models,
     * for what and graded by whom; for a chat or something made in Create, which model with which prompt.
     */
    fun about(kind: String, spec: JSONObject): String {
        fun name(o: JSONObject?) = o?.optString("name")?.ifBlank { null }?.substringAfterLast('/') ?: o?.optString("id")?.substringAfterLast('/') ?: "?"
        fun short(id: String) = id.substringAfterLast('/')
        fun names(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { name(a!!.optJSONObject(it)) }
        fun prompt(p: String) = if (p.length > 1500) p.take(1500) + "…" else p
        return when (kind) {
            "translate" -> {
                val langs = spec.optJSONArray("langs")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
                "Translate test: each model translates four short texts of rising difficulty, and a passage of literary prose where a language has one, in every direction between " +
                    "${langs.joinToString(", ")} (${count(langs.size * (langs.size - 1), "direction")}). Then ${name(spec.optJSONObject("judge"))} grades them" +
                    (spec.optJSONObject("judge2")?.let { ", and ${name(it)} the grader's own" } ?: "") + ". Each model loaded in turn (the others come back afterwards):\n" +
                    names(spec.optJSONArray("models")).joinToString("\n") { "• $it" }
            }
            "reuse" -> "Reuse check: two short questions after the same long notes (about 20,000 characters), to see how much of a long " +
                "prompt the Tiiny doesn't read again. Each model loaded in turn (the others come back afterwards):\n" +
                names(spec.optJSONArray("models")).joinToString("\n") { "• $it" }
            "memory" -> "Memory test: each model alone on the NPU in turn, the NPU's memory read empty, with the model loaded, while its " +
                "smallest request runs (twice) and after. Everything is unloaded for it; your models come back afterwards:\n" +
                names(spec.optJSONArray("models")).joinToString("\n") { "• $it" }
            "temperature" -> "Temperature test: one small sum asked three ways, after a short and a long conversation, and a longer task the same way, to see whether " +
                "the Tiiny can think at one temperature and answer at another, and what that costs in time. Each model loaded in turn " +
                "(the others come back afterwards):\n" + names(spec.optJSONArray("models")).joinToString("\n") { "• $it" }
            "decision" -> "Decision test: ${spec.optJSONArray("questions")?.length() ?: 0} questions with a known depth (Low, Medium, High), " +
                "each model loaded in turn:\n" + names(spec.optJSONArray("models")).joinToString("\n") { "• $it" }
            "speed" -> {
                val pairs = spec.optJSONArray("pairs") ?: JSONArray()
                "Speed test, ${spec.optInt("runs", 1)} run${if (spec.optInt("runs", 1) != 1) "s" else ""} per pair " +
                    "(main model + helper; everything else unloaded meanwhile):\n" +
                    (0 until pairs.length()).joinToString("\n") { i ->
                        pairs.optJSONObject(i).let { "• ${name(it?.optJSONObject("big"))} + ${name(it?.optJSONObject("small"))}" }
                    }
            }
            "quality" -> {
                val tasks = spec.optJSONArray("tasks") ?: JSONArray()
                val titles = (0 until tasks.length()).mapNotNull { tasks.optJSONObject(it) }
                    .map { it.optString("title") + if (it.has("check")) " (checked by the app)" else "" }
                val models = names(spec.optJSONArray("models"))
                val judge = name(spec.optJSONObject("judge"))
                val judge2 = spec.optJSONObject("judge2")?.let { name(it) }
                listOfNotNull(
                    if (models.isEmpty()) "No model is asked: ${judge2}'s grades of $judge's own answers, from the answers kept."
                    else "Models: " + models.joinToString(", "),
                    "Tasks (${titles.size}): " + titles.joinToString("; "),
                    if (titles.all { "(checked" in it }) "No grader: every answer is checked by the app."
                    else "Graded blind by $judge" + (judge2?.let { "; $judge's own answers by $it." } ?: "."),
                    if (spec.has("given_answers") && models.isNotEmpty()) "Only what failed before is asked again." else null,
                    "From a clean slate: only the model answering (or grading) is loaded; the others come back afterwards.",
                ).joinToString("\n")
            }
            "chat" -> spec.optJSONArray("rounds")?.let { r ->
                "Model: ${short(spec.optString("model"))}, in ${r.length()} rounds, each thought over (asked again without thinking if no list comes):\n" +
                    (0 until r.length()).joinToString("\n") { "• " + r.optJSONObject(it)?.optString("label").orEmpty() } +
                    "\nWhat was measured here goes with the first round, as it was when this was sent."
            } ?: ("Model: ${short(spec.optString("model"))}\nPrompt:\n" + prompt(spec.optString("prompt")))
            "image", "video" -> {
                val b = spec.optJSONObject("body") ?: JSONObject()
                val edits = if (b.has("images")) b.getJSONArray("images").length() else if (b.has("image")) 1 else 0
                listOfNotNull(
                    "Model: ${short(spec.optString("model"))}",
                    b.optString("size").ifBlank { null }?.let { "Size: $it" },
                    // A model that counts in frames (MiniMax-H3-Turbo) has no seconds in its request: its frames, with their seconds at 24 a second.
                    if (kind == "video") (b.optInt("frames", b.optInt("num_frames", 0)).takeIf { it > 0 }?.let { "Length: ${videoSecondsLabel(it, 24)} s · $it frames" }
                        ?: b.optString("seconds").ifBlank { null }?.let { "Length: $it s" }) else null,
                    if (kind == "image" && spec.optInt("count", 1) > 1) "Images: ${spec.optInt("count")}" else null,
                    if (edits > 0) "From ${count(edits, "image")} you gave" else null,
                    "Prompt:\n" + prompt(b.optString("prompt")),
                    b.optString("negative_prompt").ifBlank { null }?.let { "Not wanted: " + prompt(it) },
                ).joinToString("\n")
            }
            "music" -> {
                val cfg = spec.optJSONObject("config") ?: JSONObject()
                val text = listOf("description", "caption", "prompt", "tags").firstNotNullOfOrNull { cfg.optString(it).ifBlank { null } } ?: ""
                listOfNotNull(
                    "Model: ${short(spec.optString("model"))}",
                    spec.optInt("seconds", 0).takeIf { it > 0 }?.let { "Length: $it s" },
                    text.ifBlank { null }?.let { "Description:\n" + prompt(it) },
                    cfg.optString("lyrics").ifBlank { null }?.let { "Lyrics:\n" + prompt(it) },
                ).joinToString("\n")
            }
            else -> spec.optString("model").ifBlank { null }?.let { "Model: ${short(it)}" } ?: ""
        }
    }

    /** The models of a test, as the NAS needs them. */
    // "context" (5.8.31, agent 2.9.12): the model's context window where the Tiiny says it, so a grader's room is
    // never set beyond what its window leaves after the prompt. Older agents ignore it.
    private fun m(x: ModelInfo) = JSONObject().put("id", x.id).put("name", x.testKey).apply { x.contextWindow?.let { put("context", it) } }
        .put("sees_images", x.seesImages) // agent 2.9.40: a task with an image is asked only of models that see one

    fun speedSpec(pairs: List<Pair<ModelInfo, ModelInfo>>, runs: Int): JSONObject = JSONObject()
        .put("runs", runs.coerceIn(1, 5))
        .put("texts", JSONObject()
            .put("story", SpeedTexts.STORY).put("code", SpeedTexts.CODE).put("job_system", CONDENSE_SYSTEM).put("job_text", SpeedTexts.JOB_TEXT)
            // What the summary must keep (5.8.27, agent 2.9.8; older agents ignore it).
            .put("job_facts", JSONArray(SpeedTexts.JOB_FACTS)).put("job_facts_min", SpeedTexts.JOB_FACTS_MIN)
            .put("prefix_text", SpeedTexts.PREFIX_TEXT).put("q1", SpeedTexts.PREFIX_Q1).put("q2", SpeedTexts.PREFIX_Q2))
        .put("pairs", JSONArray(pairs.map { (big, small) -> JSONObject().put("big", m(big)).put("small", m(small)) }))

    fun qualitySpec(
        models: List<ModelInfo>, judge: ModelInfo, set: QualitySet = QualityMath.REFERENCE_SET, again: QualityRaw? = null,
        /** Grades the grader's own answers when it's among [models] (agent 2.5.9); null: not needed. */
        judge2: ModelInfo? = null,
        /** Per task: its own grader and the grader of that grader's answer (agent 2.6.7); absent: [judge] / [judge2]. */
        graders: Map<String, Pair<ModelInfo, ModelInfo?>> = emptyMap(),
    ): JSONObject {
        val seed = System.currentTimeMillis()
        val names = models.map { it.testKey }
        return JSONObject()
            .apply {
                // Only what failed, again (agent 2.2.2): the answers and grades that came go back, so the NAS asks the rest.
                if (again != null) {
                    val r = QualityMath.rawJson(again)
                    put("given_answers", r.getJSONArray("answers"))
                    put("given_verdicts", r.getJSONObject("verdicts"))
                    r.optJSONObject("verdicts2")?.let { put("given_verdicts2", it) }
                    // Who graded the kept tasks (agent 2.6.7), so a kept grade keeps its grader.
                    r.optJSONObject("judges")?.let { put("given_judges", it) }
                    r.optJSONObject("judges2")?.let { put("given_judges2", it) }
                }
                if (judge2 != null) put("judge2", m(judge2))
            }
            .put("models", JSONArray(models.map { m(it) }))
            .put("judge", m(judge))
            // Nothing else is sent to unload: agent 2.7.5 tests from a clean slate (only the model answering or grading).
            .put("set", set.id)
            .put("tasks", QualityMath.tasksJson(set.tasks).also { a ->
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    graders[o.optString("id")]?.let { (g, g2) -> o.put("judge", m(g)); g2?.let { o.put("judge2", m(it)) } }
                }
            })
            .put("answer_system", QualityMath.ANSWER_SYSTEM)
            .put("seed", QUALITY_SEED) // agent 2.9.8: the same seed as on the phone, so answers repeat
            .put("grade", JSONObject().put("intro", QualityMath.gradeIntro(set.id)).put("outro", QualityMath.GRADE_OUTRO)) // 5.8.161: the Truth test's own opening words
        .apply { if (QualityMath.oneTry(set.id)) put("one_try", true) } // 5.8.163: read by agent 2.9.61; an older one keeps its three tries
        .apply { if (QualityMath.isApart(set.id)) put("says", QualityMath.testName(set.id)) } // agent 2.9.62 begins a Truth run's log lines with it, 2.10.0 a Science run's too
            .put("order", JSONObject().apply {
                for (t in set.tasks) put(t.id, JSONArray(again?.order?.get(t.id) ?: QualityMath.order(names, t.id, seed)))
            })
    }

    /** A fresh set of quality tasks, written in the night shift by [judge] (its answer comes back as a chat job's). */
    fun freshSpec(judge: ModelInfo, prompt: String, checker: ModelInfo? = null, before: List<QualityTask> = emptyList()): JSONObject = JSONObject().put("model", judge.id)
        .put("system", QualityMath.FRESH_SYSTEM).put("prompt", prompt).put("max_tokens", FRESH_TOKENS).put("thinking", "off")
        // Agent 2.9.40: a second model checks the tasks in the same job (its reply comes back beside the writer's).
        // Agent 2.9.55: "tail" goes after the writer's reply: the tasks in use before, checked too (an older agent leaves
        // it out, and they stay unchecked as before).
        .apply { if (checker != null) put("check", JSONObject().put("model", checker.id).put("name", checker.name).put("needs", "list").put("tail", QualityMath.checkTail(before)).put("system", QualityMath.CHECK_SYSTEM).put("head", QualityMath.CHECK_HEAD).put("max_tokens", checkRoom(before)).put("seed", QUALITY_SEED)) }

    /** The recommendation review's rounds for [model], one question after the other (agent 2.5.11). */
    fun recsSpec(model: ModelInfo, rs: List<Recs.Round>): JSONObject = JSONObject().put("model", model.id)
        .put("system", Recs.SYSTEM).put("max_tokens", 8000)
        // At night there's time to think it over: with 8000 tokens Qwen3.8-27B thought until the cap in every round
        // (about 9 minutes each) and never got to its list. Agent 2.5.13; older ones keep 8000.
        .put("think_tokens", RECS_THINK_TOKENS)
        // Lookups the model may make per round, follow-ups included (agent 2.6.4).
        .put("lookups", Recs.LOOKUPS)
        .put("rounds", JSONArray().also { a ->
            rs.forEach { r ->
                a.put(JSONObject().put("label", r.label).put("prompt", r.prompt).put("research_head", Recs.RESEARCH_HEAD)
                    // Looked up on the web by the agent before the question (2.5.14): Hugging Face ids and names.
                    .put("research", JSONArray(r.research.map { JSONObject().put("id", it.id).put("name", it.name) }))
                    // Searches for leaderboards that compare several (agent 2.6.3; older ones skip them).
                    .put("compare", JSONArray(r.compare.map { (q, names) -> JSONObject().put("q", q).put("names", JSONArray(names)) }))
                    .put("compare_head", Recs.COMPARE_HEAD))
            }
        })

    /**
     * Which set a part of a new Quality set renews, by its NAS job (5.8.80). It stood in the job's title before
     * ("… · for fresh1797767079709 · …"), where the queue and the log showed it. Kept for the newest 40 jobs.
     */
    fun rememberFreshFor(ctx: Context, jobId: String, baseId: String) {
        val p = ctx.getSharedPreferences("nas_fresh_for", Context.MODE_PRIVATE)
        val order = (p.getString("order", "").orEmpty().split(',').filter { it.isNotBlank() && it != jobId } + jobId)
        p.edit().apply {
            for (old in order.dropLast(40)) remove("for|$old")
            putString("for|$jobId", baseId)
            putString("order", order.takeLast(40).joinToString(","))
        }.apply()
    }

    /** The set a part's job renews: as remembered, else from a title of before 5.8.80; null unknown. */
    fun freshFor(ctx: Context, jobId: String, title: String): String? =
        ctx.getSharedPreferences("nas_fresh_for", Context.MODE_PRIVATE).getString("for|$jobId", null)
            ?: title.substringAfter(" · for ", "").substringBefore(" · ").ifBlank { null }

    // Jobs sent before 5.4.10 carry the old titles ("Quality test: a new Quality set of tasks (by X)").
    fun isFresh(title: String) = title.startsWith(FRESH_TITLE) || title.startsWith("Quality test: a new Quality set")
    fun isRecs(title: String) = title.startsWith(RECS_TITLE)

    /** The model in a title: "… · by X", "… · reviewed by X", or the older "… (by X)". */
    fun byOf(title: String, unknown: String) =
        if ("(by " in title) title.substringAfter("(by ").removeSuffix(")") else title.substringAfterLast(" by ", unknown)

    const val RECS_THINK_TOKENS = 24000

    /** Room for a fresh set's JSON. Thinking is off for it: Qwen3.8 thought for 50,000 characters and never got to the tasks. */
    const val FRESH_TOKENS = 12000

    /**
     * Room for the check (it thinks, and answers with a short list). Twice as much where the tasks before are checked
     * too (5.8.146): twice the tasks to work through, and an answer cut off is no check at all.
     */
    fun checkRoom(before: List<QualityTask>) = if (before.isEmpty()) FRESH_TOKENS else FRESH_TOKENS * 2

    /**
     * Brings a finished job into the app: speed raws and quality answers through the same numbers as a phone test,
     * made files into the Gallery, an NPU fault into the fault log. Returns the text to show. Blocking.
     */
    fun import(ctx: Context, st: StudioViewModel, j: NasAgent.NasJob): String = import(ctx, st.tests, { st.addResult(it) }, st.store, j)

    fun import(ctx: Context, tests: Tests, add: (ResultEntry) -> Unit, store: ResultStore, j: NasAgent.NasJob): String = synchronized(lock) {
        // Brought in already (its deletion on the NAS failed, or a second sync saw it): never twice.
        val done = ctx.getSharedPreferences("nas_imported", Context.MODE_PRIVATE)
        if (j.status == "done" && done.contains(j.id)) return "${j.title}: brought in already"
        importOnce(ctx, tests, add, store, j).also {
            if (j.status == "done") done.edit().putLong(j.id, System.currentTimeMillis()).apply {
                // Kept for 30 days: a job id never comes back after that.
                val old = System.currentTimeMillis() - 30 * 86_400_000L
                done.all.forEach { (k, v) -> if ((v as? Long ?: 0L) < old) remove(k) }
            }.apply()
        }
    }

    /** One sync or import at a time: two at once brought the same finished job in twice. */
    private val lock = Any()

    private fun importOnce(ctx: Context, tests: Tests, add: (ResultEntry) -> Unit, store: ResultStore, j: NasAgent.NasJob): String {
        JobTime.finished(ctx, j)
        HelperNas.jobGone()  // its result is here: the helper no longer waits for "the test on the NAS"
        val c = connectors(ctx)
        val res = NasAgent.jobResult(c, j.id)
        res.optJSONObject("fault")?.let { f ->
            val models = f.optJSONArray("models")?.let { a -> (0 until a.length()).map { a.optString(it).substringAfterLast('/') } } ?: emptyList()
            FaultLog.record(ctx, f.optLong("at"), models, f.optDouble("temp"))
        }
        // An NPU fault or a hot Tiiny during a test: noted with its results (agent 2.2).
        val note = SpeedRecord.noteOf(res.has("fault"), res.optDouble("temp_max"))
        // A speed test: the pairs asked that didn't come back can be tested again on their own.
        if (j.kind == "speed") {
            val raws = res.optJSONArray("raws") ?: JSONArray()
            tests.speedImported(j.id, (0 until raws.length()).mapNotNull { raws.optJSONObject(it) }.map { SpeedMath.raw(it) }
                .filter { it.runs.isNotEmpty() }.map { it.bigId to it.smallId }.toSet())
        }
        // A stopped or failed test brings what it had (5.8.31, NAS agent 2.9.12, which keeps each finished model, pair,
        // answer and grade as it comes): kept like any other result, under the job's own line. Before, it was dropped.
        val unfinished = j.status != "done"
        val head = "${j.title}: ${j.summary.ifBlank { j.status }}"
        if (unfinished) {
            val has = when (j.kind) {
                "speed" -> (res.optJSONArray("raws")?.length() ?: 0) > 0
                "decision", "temperature", "memory", "reuse", "translate" -> (res.optJSONArray("results")?.length() ?: 0) > 0
                "quality" -> (res.optJSONObject("raw")?.optJSONArray("answers")?.length() ?: 0) > 0
                else -> false
            }
            if (!has) return head
        }
        val out = when (j.kind) {
            "speed" -> {
                val raws = res.optJSONArray("raws") ?: JSONArray()
                val texts = (0 until raws.length()).mapNotNull { i ->
                    raws.optJSONObject(i)?.let { o ->
                        val raw = SpeedMath.raw(o)
                        if (raw.runs.isEmpty()) null else "${raw.bigName} + ${raw.smallName}: " + tests.keepSpeed(raw, "nas", note, at = j.finished, took = o.optDouble("took")).replace("\n", " ")
                    }
                }
                val lines = res.optJSONArray("lines")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { "failed" in it } } ?: emptyList()
                "Speed test on the NAS: ${count(texts.size, "pair")}. Results in 📊 Statistics.\n" +
                    (texts + lines).joinToString("\n")
            }
            "decision" -> {
                val a = res.optJSONArray("results") ?: JSONArray()
                val list = (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(DecisionRecord::from) }
                tests.keepDecision(list, at = j.finished.takeIf { it > 0 } ?: System.currentTimeMillis(), by = "nas")
                DecisionTest.summary(list)
            }
            "translate" -> {
                val list = TranslateTest.fromNas(res, j.finished.takeIf { it > 0 } ?: System.currentTimeMillis())
                tests.keepTranslate(list)
                for (r in list) ApiLog.add("Translate test, ${r.logLine()}", "Test", isProblem = false)
                TranslateTest.summary(list) + TranslateTest.failedOnNas(res).let { if (it.isBlank()) "" else "\nNot through: $it" }
            }
            "reuse" -> {
                val list = ReuseTest.fromNas(res, j.finished.takeIf { it > 0 } ?: System.currentTimeMillis())
                tests.keepReuse(list)
                for (r in list) ApiLog.add("Reuse check, ${r.line()}", "Test", isProblem = false)
                ReuseTest.summary(list) + ReuseTest.failedOnNas(res).let { if (it.isBlank()) "" else "\nNot checked: $it" }
            }
            "memory" -> {
                val list = MemoryTest.fromNas(res, j.finished.takeIf { it > 0 } ?: System.currentTimeMillis(), tests.installedModels + tests.knownModels)
                tests.keepMem(list)
                for (r in list) ApiLog.add("Memory test, ${r.line()}", "Test", isProblem = false)
                MemoryTest.summary(list) + MemoryTest.failedOnNas(res).let { if (it.isBlank()) "" else "\nNot measured: $it" }
            }
            "temperature" -> {
                val list = TempTest.fromNas(res, j.finished.takeIf { it > 0 } ?: System.currentTimeMillis())
                tests.keepTemp(list)
                for (r in list) ApiLog.add(r.report, "Test", isProblem = false)
                TempTest.summary(list)
            }
            "quality" -> tests.noteGrading(res.optJSONObject("raw")?.optJSONObject("grade_took"), res.optJSONObject("raw")?.optString("set").orEmpty()).let { _ -> tests.keepQuality(QualityMath.raw(res.optJSONObject("raw") ?: JSONObject()), "nas", note, replaces = tests.againOf(j.id), ranAt = j.finished, started = j.started.takeIf { it > 0 } ?: j.created, redo = tests.redoOf(j.id)) }
            "chat" -> if (isFresh(j.title)) tests.keepFresh(res.optString("text"), byOf(j.title, "the strongest model"),
                j.title.substringAfter(" · tasks ", "").substringBefore(" · ").split(',').filter { it.isNotBlank() }.ifEmpty { null },
                freshFor(ctx, j.id, j.title), res.optString("check").takeIf { it.isNotBlank() }, res.optString("check_by"))
            else if (isRecs(j.title)) try {
                "Recommendation review on the NAS: " + Recs.fromNas(ctx, j.id, byOf(j.title, "the Tiiny's AI"), res.optJSONArray("texts"), res.optJSONArray("research"))
            } catch (e: MediaException) {
                ApiLog.add("Recommendation review on the NAS: ${e.message}", "Models", isProblem = true)
                "Recommendation review on the NAS failed: ${e.message}"
            }
            else {
                val e = ResultEntry(store.newId(), "answer", "Answer: ${j.title.take(60)}", emptyList(), res.optString("text"), res.optString("model"), System.currentTimeMillis())
                add(e)
                "${j.title}: in the Gallery"
            }
            else -> {
                val id = store.newId()
                val dir = java.io.File(ctx.cacheDir, "nas-job").apply { mkdirs() }
                val files = j.files.map { name ->
                    // A name from the NAS is used only as a plain file name in the cache, and the copy always goes.
                    val tmp = java.io.File(dir, name.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[^\\w.-]"), "_").ifBlank { "file" })
                    try {
                        NasAgent.jobFile(c, j.id, name, tmp)
                        store.saveFile(id, name, tmp.readBytes())
                    } finally {
                        tmp.delete()
                    }
                }
                val kind = mapOf("image" to "image", "video" to "video", "music" to "song", "speech" to "speech").getValue(j.kind)
                // With the model that made it (5.8.157; agent 2.9.59 sends it): a result made on the NAS had none, so the
                // Gallery didn't name what made it and showed no rating buttons (ResultCard.kt). Blank from an older agent.
                add(ResultEntry(id, kind, j.title.take(80), files, j.title, res.optString("model"), System.currentTimeMillis()))
                "${j.title}: in the Gallery"
            }
        }
        return if (unfinished) "$head\nWhat it had finished is kept:\n$out" else out
    }

    /**
     * Fetches every finished job not yet brought in (and deletes it on the NAS). Quietly does nothing without a NAS
     * agent, or with one older than 2.0. Returns what came in, in the log's words, and the jobs still waiting or running.
     */
    fun sync(ctx: Context, st: StudioViewModel, skip: Set<String> = emptySet()): Pair<List<String>, List<NasAgent.NasJob>?> = synchronized(lock) {
        if (!ready(ctx)) return emptyList<String>() to emptyList()
        val c = connectors(ctx)
        val all = try {
            NasAgent.jobs(c, log = false)
        } catch (e: Exception) {
            // Not reached: the queue isn't known (null), which is not the same as empty (5.8.28).
            return emptyList<String>() to null
        }
        val texts = ArrayList<String>()
        // Something made at night that failed stays on the NAS, listed in the queue with ↻ Again (and ✕): told once.
        val seen = ctx.getSharedPreferences("nas_failed", Context.MODE_PRIVATE)
        for (j in all) {
            if (j.active || j.id in skip) continue
            try {
                if (j.status == "failed" && j.kind in MADE) {
                    if (!seen.contains(j.id)) {
                        texts += textInLog(j, import(ctx, st, j).also { st.tests.jobDone(j.id, it) })
                        seen.edit().putBoolean(j.id, true).apply()
                    }
                    continue
                }
                // Brought in before, only its removal on the NAS failed (5.8.29): tried again without a word. It was
                // reported as "couldn't bring in" and "brought in already" at every reading of the queue.
                if (j.status == "done" && ctx.getSharedPreferences("nas_imported", Context.MODE_PRIVATE).contains(j.id)) {
                    runCatching { NasAgent.deleteJob(c, j.id, log = false) }
                    continue
                }
                val text = import(ctx, st, j)
                texts += textInLog(j, text)
                st.tests.jobDone(j.id, text)
                // Its removal failing is not "couldn't bring in": the result is here.
                runCatching { NasAgent.deleteJob(c, j.id, log = false) }
                    .onFailure { ApiLog.add("${inLog(j)} is brought in; the NAS didn't answer when asked to remove it there (tried again later)", "Automate") }
            } catch (e: Exception) {
                // Gone meanwhile (taken out with ✕ while it stopped): nothing to bring in, nothing to report.
                if ("HTTP 404" !in (e.message ?: "")) ApiLog.add("Couldn't bring in ${inLog(j)} from the NAS: ${e.message}", "Automate", isProblem = true)
            }
        }
        // A result's first line, and for a result whose first line is only a heading (the Translate test: "…:") the rest too.
        if (texts.isNotEmpty()) ApiLog.add("From the NAS: " + texts.joinToString(" | ") { t -> t.lineSequence().first().let { if (it.endsWith(":")) t.lines().filter { l -> l.isNotBlank() }.joinToString(" | ") else it } }, "Automate")
        return texts to all.filter { it.active || (it.status == "failed" && it.kind in MADE) }
    }

    /** The kinds of things made (not tests): a failed one can be tried again from the queue. */
    val MADE = setOf("image", "video", "music", "speech", "chat")
}
