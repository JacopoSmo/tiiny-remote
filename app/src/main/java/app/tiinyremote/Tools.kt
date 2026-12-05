package app.tiinyremote

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL

/** How a running tool reports progress, and how it learns it was cancelled. */
class Progress(
    val update: (message: String, percent: Int?) -> Unit,
    val cancelled: () -> Boolean,
)

/** Wraps an id the device gave a long job (video or 3D task) so a cancel can reach it. */
class RemoteJob {
    @Volatile
    var cancelPath: Pair<String, String>? = null // method to path
}

/**
 * The media tools, sending the same requests Tiiny Studio sends (rust/studio-core/src/media in its repository).
 * Everything here blocks: run it on Dispatchers.IO.
 */
object Tools {

    private fun b64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.DEFAULT)

    private fun check(p: Progress) {
        if (p.cancelled()) throw MediaException("Cancelled")
    }

    private fun short(model: String) = model.substringAfterLast('/')

    fun fmtDuration(sec: Long): String = when {
        sec >= 3600 -> "${sec / 3600} h ${sec % 3600 / 60} min"
        sec >= 60 -> "${sec / 60} min" + (if (sec % 60 > 0) " ${sec % 60} s" else "")
        else -> "$sec s"
    }

    // ---------------- loading models for a job (Tiiny Studio's make_room / put_back) ----------------

    /** log = false for the checks repeated every few seconds while a model loads (failures are still logged). */
    fun runningIds(c: DeviceClient, log: Boolean = true): Set<String> {
        val run = c.request("GET", "/api/v1/models/running", null, 15, log = log).json()
        val list = run.optJSONObject("instances")?.optJSONArray("running") ?: return emptySet()
        return (0 until list.length()).mapNotNull { list.optJSONObject(it)?.optString("model_id")?.takeIf { s -> s.isNotBlank() } }.toSet()
    }

    /**
     * The models ready to answer: an instance with status "running" and progress 100. A model shows among the running
     * ones while it still loads, and answers "is not loaded" until then (Tiiny Studio's DEVICE-API; the NAS agent's
     * ready_ids).
     */
    fun readyIds(c: DeviceClient): Set<String> {
        val run = c.request("GET", "/api/v1/models/running", null, 15, log = false).json()
        val list = run.optJSONObject("instances")?.optJSONArray("running") ?: return emptySet()
        return (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            .filter { it.optString("status") == "running" && it.optDouble("progress", 100.0) >= 100.0 }
            .mapNotNull { it.optString("model_id").takeIf { s -> s.isNotBlank() } }.toSet()
    }

    fun waitLoaded(c: DeviceClient, model: String, p: Progress, limitMs: Long = 420_000) {
        val until = System.currentTimeMillis() + limitMs // the biggest models take about 2 minutes
        while (System.currentTimeMillis() < until) {
            check(p)
            if (model in readyIds(c)) return
            Thread.sleep(3_000)
        }
        throw MediaException("${short(model)} didn't finish loading.")
    }

    /**
     * What to unload to free [need] percent of the NPU, from the loaded models' shares (id → %): the smallest single
     * model that frees enough, else the fewest together (largest first); empty when even all of them aren't enough.
     * The Tiiny's own suggestion is one model at a time, often too small: models were unloaded for nothing.
     */
    fun pickRoom(loaded: Map<String, Double>, need: Double): List<String> {
        if (need <= 0) return emptyList()
        loaded.filter { it.value >= need }.minByOrNull { it.value }?.let { return listOf(it.key) }
        val out = ArrayList<String>()
        var freed = 0.0
        for ((id, npu) in loaded.entries.sortedByDescending { it.value }) {
            if (freed >= need) break
            out.add(id)
            freed += npu
        }
        return if (freed >= need) out else emptyList()
    }

    /** Asks the Tiiny to load [id] (after any answer being written); [wait]: until it's loaded. */
    fun launch(c: DeviceClient, id: String, p: Progress, wait: Boolean = true) {
        NpuGate.awaitQuiet(id)
        val r = c.request("POST", "/api/v1/models/${c.quote(id)}/launch", JSONObject().put("model_id", id), 120)
        if (!r.ok) throw MediaException("${short(id)}: ${r.error()}")
        if (wait) waitLoaded(c, id, p)
    }

    /** Asks the Tiiny to unload [id]; returns whether it agreed. */
    fun stop(c: DeviceClient, id: String): Boolean = c.request("POST", "/api/v1/models/${c.quote(id)}/stop", null, 120).ok

    /** Loads `target`, unloading what must go to make room (as little as possible). Returns what it unloaded. */
    fun makeRoom(c: DeviceClient, target: String, p: Progress): List<String> {
        if (target in runningIds(c)) return emptyList()
        val unloaded = ArrayList<String>()
        for (round in 0 until 4) {
            val plan = c.request("GET", "/api/v1/models/${c.quote(target)}/unload_candidate", null, 30)
            if (!plan.ok) throw MediaException(plan.error())
            val o = plan.json()
            // Fits only with NPU_MARGIN to spare: filled to exactly 100%, the load hangs.
            val spare = o.optDouble("npu_available") - o.optDouble("npu_required")
            if (!o.optBoolean("unload_required", false) && !(spare < NPU_MARGIN)) break
            val need = o.optDouble("npu_required") - o.optDouble("npu_available") + if (!o.optBoolean("unload_required", false)) NPU_MARGIN else 0.0
            val loaded = try {
                val list = c.request("GET", "/api/v1/models/running", null, 15, log = false).json()
                    .optJSONObject("instances")?.optJSONArray("running") ?: JSONArray()
                (0 until list.length()).mapNotNull { list.optJSONObject(it) }
                    .filter { it.optString("model_id").isNotBlank() && it.optString("model_id") != target && !it.optDouble("npu_usage").isNaN() }
                    .associate { it.optString("model_id") to it.optDouble("npu_usage") }
            } catch (e: Exception) {
                emptyMap()
            }
            val victims = (if (!need.isNaN()) pickRoom(loaded, need) else emptyList()).ifEmpty {
                o.optJSONArray("model_id")?.let { a -> (0 until a.length()).map { a.optString(it) } }
                    ?: listOfNotNull(o.optJSONObject("candidate")?.optString("model_id"))
            }
            for (v in victims.filter { it.isNotBlank() }) {
                p.update("Unloading ${short(v)} to make room", null)
                if (!stop(c, v)) throw MediaException("Couldn't unload ${short(v)}")
                unloaded.add(v)
            }
        }
        p.update("Loading ${short(target)}", null)
        launch(c, target, p, wait = false)
        try {
            waitLoaded(c, target, p, LOAD_PATIENCE_MS)
        } catch (e: MediaException) {
            // As the NAS agent does: a load that hangs beside the others (the NPU full to the last percent) is tried
            // again once, with the biggest other model unloaded (it comes back afterwards like the rest).
            check(p)
            val big = try {
                val list = c.request("GET", "/api/v1/models/running", null, 15, log = false).json()
                    .optJSONObject("instances")?.optJSONArray("running") ?: JSONArray()
                (0 until list.length()).mapNotNull { list.optJSONObject(it) }
                    .filter { it.optString("model_id").let { id -> id.isNotBlank() && id != target } && it.optString("status") == "running" }
                    .maxByOrNull { it.optDouble("npu_usage", 0.0) }?.optString("model_id")
            } catch (x: Exception) {
                null
            } ?: throw e
            ApiLog.add("${short(target)} didn't finish loading in ${LOAD_PATIENCE_MS / 60_000} min beside the others: unloading ${short(big)} and trying again.", "Models", isProblem = true)
            p.update("Unloading ${short(big)} (the load hung)", null)
            stop(c, target)
            stop(c, big)
            unloaded.add(big)
            launch(c, target, p, wait = false)
            waitLoaded(c, target, p)
        }
        return unloaded
    }

    /** How long a load may take before it counts as hung (the biggest take about 2 minutes); as the agent's LOAD_PATIENCE_S. */
    const val LOAD_PATIENCE_MS = 5 * 60_000L

    /** After a job: if models had to make room, unload `target` and load them back. */
    fun putBack(c: DeviceClient, target: String, unloaded: List<String>, p: Progress) {
        if (unloaded.isEmpty()) return
        p.update("Unloading ${short(target)}", null)
        stop(c, target)
        for (m in unloaded) {
            p.update("Loading ${short(m)} back", null)
            try { launch(c, m, p, wait = false) } catch (e: MediaException) { throw MediaException("Couldn't load back ${e.message}") }
        }
        for (m in unloaded) waitLoaded(c, m, p)
    }

    /**
     * How a chat model thinks, from its /v1/models entry: "switch" (enable_thinking on or off), "always"
     * (reasons whatever it's sent, like gpt-oss: only the effort can change) or "none". Looked up once per model.
     */
    fun thinkingMode(c: DeviceClient, model: String): String {
        thinkingModes[c.base + " " + model]?.let { return it }
        val data = try {
            c.request("GET", "/v1/models", null, 15).json().optJSONArray("data")
        } catch (e: Exception) {
            null
        }
        var t: JSONObject? = null
        if (data != null) for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            if (item.optString("id") == model) t = item.optJSONObject("thinking")
        }
        // Only gpt-oss truly can't stop (and refuses enable_thinking). A model reported as thinking but not switchable
        // (Ornith-1.5) switches off with enable_thinking all the same (tiiny-api-notes: "the store is right").
        val mode = when {
            model.contains("gpt-oss") -> "always"
            t == null -> "switch"
            !t.optBoolean("supported", false) -> "none"
            else -> "switch"
        }
        if (t != null) thinkingModes[c.base + " " + model] = mode // only what the Tiiny actually said is kept
        return mode
    }

    /**
     * Thinking on or off for one request, the same way everywhere: gpt-oss ("always") by its effort ([effort] on,
     * "low" off); every other model by enable_thinking, "none" too: a model that reports it can't think may reason
     * anyway (Qwen-Image's prompt enhancers) unless told not to; the flag is ignored where it means nothing.
     */
    fun thinking(body: JSONObject, mode: String, on: Boolean, effort: String = "medium"): JSONObject = body.apply {
        if (mode == "always") put("reasoning_effort", if (on) effort else "low")
        else put("chat_template_kwargs", JSONObject().put("enable_thinking", on && mode == "switch"))
    }

    /**
     * Qwen's own sampling for its models (model card, "Best Practices"): thinking temperature 0.6, top_p 0.95, top_k 20;
     * without thinking 0.7, 0.8, 20. Qwen warns that greedy decoding makes thinking repeat endlessly, and the app sent
     * nothing before (whatever the Tiiny then used). [penalty] (presence_penalty, Qwen: 0 to 2) after a loop. Other
     * models keep their own defaults; a model whose request refuses these is asked without them from then on.
     */
    fun sampling(body: JSONObject, model: String, thinking: Boolean, penalty: Double = 0.0): JSONObject = body.apply {
        if (model in noSampling) return@apply
        if (model.contains("qwen", ignoreCase = true)) {
            put("temperature", if (thinking) 0.6 else 0.7)
            put("top_p", if (thinking) 0.95 else 0.8)
            put("top_k", 20)
        }
        if (penalty > 0) put("presence_penalty", penalty)
    }

    /** Models whose request refused the sampling settings (see [sampling]). */
    private val noSampling = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Was [e] the Tiiny refusing the sampling settings? Then they're left out for [model] from now on (true: ask again). */
    fun samplingRefused(e: Exception, model: String, body: JSONObject): Boolean {
        val sent = listOf("temperature", "top_p", "top_k", "presence_penalty").any { body.has(it) }
        if (!sent || model in noSampling || !Regex("(?i)top_k|top_p|presence_penalty|temperature")
                .containsMatchIn(e.message ?: "")) return false
        noSampling.add(model)
        ApiLog.add("$model refused the sampling settings (${e.message?.take(120)}): asked without them from now on", "Chat", isProblem = true)
        return true
    }

    /**
     * Watches the thinking stream for a loop: once past 6,000 characters, every 1,500 more, the last 300 characters
     * are looked up in all of it; found three times or more, the model is going round in circles ([looped]).
     */
    class LoopWatch {
        private val text = StringBuilder()
        private var next = 6_000
        @Volatile var looped = false
            private set

        fun feed(piece: String) {
            if (looped || piece.isEmpty()) return
            text.append(piece)
            if (text.length < next) return
            next = text.length + 1_500
            val tail = text.substring(text.length - 300)
            var n = 0
            var at = text.indexOf(tail)
            while (at >= 0 && n < 3) { n++; at = text.indexOf(tail, at + tail.length) }
            if (n >= 3) looped = true
        }

        val length get() = text.length

        /** A model that thinks inside <think>…</think> in its answer (not as reasoning): that part is watched too. */
        private var inThink = false
        fun feedContent(piece: String) {
            if (piece.isEmpty()) return
            var rest = piece
            while (rest.isNotEmpty()) {
                if (inThink) {
                    val end = rest.indexOf("</think>")
                    if (end < 0) { feed(rest); return }
                    feed(rest.substring(0, end)); inThink = false; rest = rest.substring(end + 8)
                } else {
                    val start = rest.indexOf("<think>")
                    if (start < 0) return
                    inThink = true; rest = rest.substring(start + 7)
                }
            }
        }
    }

    /** What thinkingMode found per model, so helpers called several times at once don't each ask again. */
    private val thinkingModes = java.util.concurrent.ConcurrentHashMap<String, String>()

    // ---------------- images ----------------

    /** The picture forming, while an image is made with live preview on (and the step it shows); null otherwise. */
    val livePreview = kotlinx.coroutines.flow.MutableStateFlow<Pair<ByteArray, Int>?>(null)
    /** Whether the progress card shows the preview (switchable while the image is being made). */
    val showPreview = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** Each image model's own step count, as its live route tells it ("… between 1 and steps (40)"). */
    private val modelSteps = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /**
     * One image through the streaming route, with a preview every `every` steps (TiinyPaint's way: each preview is
     * a decode of the image so far, ~2.5 s per megapixel, so it makes the image slower). Returns the image as
     * base64, or null when that route can't make it (then the normal one is used).
     */

    private fun imageStreamed(c: DeviceClient, body: JSONObject, steps0: Int?, every: Int, p: Progress, again: Boolean = true): String? {
        val steps = steps0 ?: modelSteps[body.optString("model")]
        val (w, h) = body.optString("size").split("x").mapNotNull { it.trim().toIntOrNull() }.let { if (it.size == 2) it[0] to it[1] else return null }
        val s = JSONObject(body.toString()).put("width", w).put("height", h).put("app_id", "tiinyremote")
        s.remove("size"); s.remove("n"); s.remove("response_format")
        // Which steps to show: every `every` up to the step count. The model's own isn't known until its first refusal
        // names it; until then up to 30 (a model with fewer steps refuses, and the retry uses its count).
        val last = steps ?: 30
        val shown = (every until last step every).toList()
        if (shown.isEmpty()) return null // too few steps for previews
        s.put("stream_return_steps", JSONArray(shown))
        var image: String? = null
        var failed: String? = null
        val seen = LinkedHashMap<String, Int>() // what the stream sent, for the log: kind → count
        val fields = HashMap<String, String>() // kind → the fields of its first event
        val r = c.sse("/v1/image/generate/stream", s, 3600, { p.cancelled() }) { event0, data ->
            val o = try { JSONObject(data) } catch (e: Exception) { return@sse }
            // The kind is the SSE event name, or a field in the data when the stream has no event lines.
            val event = if (event0 != "message") event0 else o.optString("event").ifBlank { o.optString("type").ifBlank { o.optString("status") } }
            if (event !in seen) fields[event] = o.keys().asSequence().joinToString(",")
            seen[event] = (seen[event] ?: 0) + 1
            when {
                event == "preview" -> {
                    val step = o.optInt("step")
                    // Each preview names the model's step count: shown with the step, kept for its next images.
                    val total = o.optInt("total_steps").takeIf { it > 0 } ?: steps
                    if (steps0 == null && total != null) modelSteps[body.optString("model")] = total
                    o.optString("image").ifBlank { o.optString("preview") }.let { it.substringAfter("base64,", it) }.takeIf { it.length > 100 }
                        ?.let { try { livePreview.value = unb64(it) to step } catch (e: Exception) { } }
                    p.update("Step $step" + (total?.let { " of $it" } ?: ""), total?.let { step * 100 / it })
                }
                event == "completed" -> image = o.optString("image").let { it.substringAfter("base64,", it) }.takeIf { it.length > 100 }
                event == "error" || o.optString("status") == "error" -> {
                    ApiLog.add("image/generate/stream error: ${data.take(300)}", "Create")
                    failed = o.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                        ?: o.optString("error").takeIf { it.isNotBlank() && !it.startsWith("{") }
                        ?: o.optString("message").ifBlank { o.optString("detail").ifBlank { "unknown" } }
                }
            }
        }
        if (seen.isNotEmpty()) ApiLog.add("image stream sent: " + seen.entries.joinToString(", ") { "${it.key.ifBlank { "?" }} ×${it.value} (${fields[it.key]})" }, "Create")
        if (!r.ok) {
            if (r.code == 404 || r.code == 405) return null // no such route on this TiinyOS: the normal one
            throw MediaException(r.error())
        }
        // Whatever went wrong with the live route (just loaded: "backend fail"; something it doesn't take), the normal
        // route still makes the image, only without previews.
        failed?.let { f ->
            // Without a step count the previews were guessed; the answer names the model's own: once more with it.
            Regex("steps \\((\\d+)\\)").find(f)?.groupValues?.get(1)?.toIntOrNull()?.let { n ->
                if (steps0 == null && again && modelSteps[body.optString("model")] != n) {
                    modelSteps[body.optString("model")] = n
                    return imageStreamed(c, body, null, every, p, again = false)
                }
            }
            return null
        }
        return image
    }

    /** The image request (one image; the seed is added per image), the same on the phone and for the night shift. */
    fun imageBody(model: String, prompt: String, negative: String, size: String, steps: Int?, guidance: Double?, sources: List<String>): JSONObject {
        val body = JSONObject().put("model", model).put("prompt", prompt).put("n", 1)
            .put("response_format", "b64_json")
        if (negative.isNotBlank()) body.put("negative_prompt", negative)
        if (size.isNotBlank()) body.put("size", size)
        steps?.let { body.put("steps", it) }
        guidance?.let { body.put("guidance_scale", it) }
        if (sources.size == 1) body.put("image", sources[0])
        else if (sources.size > 1) body.put("images", JSONArray(sources))
        return body
    }

    fun image(
        c: DeviceClient, store: ResultStore, model: String, prompt: String, negative: String,
        size: String, steps: Int?, seed: Long?, sources: List<String>, p: Progress,
        count: Int = 1, guidance: Double? = null, previewEvery: Int = 0,
    ): ResultEntry {
        val body = imageBody(model, prompt, negative, size, steps, guidance, sources)
        val n = count.coerceIn(1, 4)
        val verb = if (sources.isEmpty()) "Generating" else "Editing"
        val id = store.newId()
        val files = ArrayList<String>()
        // The device makes one image per request, so several are separate requests with consecutive seeds.
        for (i in 0 until n) {
            seed?.let { body.put("seed", it + i) }
            var got: String? = null
            if (previewEvery > 0) try {
                p.update(if (n == 1) "$verb the image" else "$verb image ${i + 1} of $n", if (n > 1) i * 100 / n else null)
                got = imageStreamed(c, body, steps, previewEvery, p)
            } finally {
                livePreview.value = null
            }
            if (got == null) for (attempt in 0..6) {
                check(p)
                p.update(
                    if (attempt > 0) "Waiting for the model to warm up" else if (n == 1) "$verb the image" else "$verb image ${i + 1} of $n",
                    if (n > 1) i * 100 / n else null,
                )
                val r = c.request("POST", "/v1/images/generations", body, 3600)
                val data = r.json().optJSONArray("data")
                if (r.ok && data != null && data.length() > 0) {
                    got = data.getJSONObject(0).optString("b64_json").takeIf { it.isNotEmpty() }
                    if (got == null) throw MediaException("The Tiiny sent no image back.")
                    break
                }
                // A freshly loaded image model answers "backend fail" for a while: wait and try again.
                if (!r.error().contains("backend fail") || attempt == 6) {
                    if (files.isNotEmpty()) break // keep the images that did come out
                    throw MediaException(r.error())
                }
                Thread.sleep(10_000)
            }
            if (got == null) break
            files.add(store.saveFile(id, if (n == 1) "image.png" else "image_${i + 1}.png", unb64(got)))
        }
        val mode = if (sources.isEmpty()) "Image" else "Edited image"
        val details = listOfNotNull(
            size.takeIf { it.isNotBlank() }?.replace("x", " × "),
            steps?.let { "$it steps" }, guidance?.let { "cfg $it" }, seed?.let { "seed $it" },
        ).joinToString(" · ")
        return ResultEntry(id, "image", "$mode: ${prompt.take(60)}", files, "$prompt\n$details".trim(), model, System.currentTimeMillis())
    }

    /** Reads the text in a picture with an OCR model (Image-to-Text). */
    fun ocr(c: DeviceClient, store: ResultStore, model: String, image: String, p: Progress): ResultEntry {
        p.update("Reading the text", null)
        val r = c.request(
            "POST", "/v1/ocr?model=${c.quote(model)}",
            JSONObject().put("input", image).put("response_format", "json"), 300,
        )
        var text: String? = null
        if (r.ok) {
            text = r.json().optJSONArray("data")?.optJSONObject(0)?.optString("text")
        } else if (r.code == 400 && "chat/completions" in r.error()) {
            // TiinyOS 1.1.0: GLM-OCR answers through the chat route (/v1/ocr says so), over USB too.
            text = ocrByChat(c, model, image)
        } else if (r.error().contains("endpoint not found", ignoreCase = true)) {
            // GLM-OCR isn't routed by the gateway: ask its own container (Wi-Fi/LAN only), as Tiiny Studio does.
            text = ocrDirect(c, model, image)
        }
        if (text == null) throw MediaException(r.error())
        val id = store.newId()
        return ResultEntry(id, "ocr", "Text from image", emptyList(), text.trim(), model, System.currentTimeMillis())
    }

    /** Reads a PDF's rendered pages one by one into one text, with page markers. */
    fun ocrPages(c: DeviceClient, store: ResultStore, model: String, name: String, pages: List<String>, total: Int, p: Progress): ResultEntry {
        val out = StringBuilder()
        for ((i, page) in pages.withIndex()) {
            check(p)
            p.update("Reading page ${i + 1} of ${pages.size}", i * 100 / pages.size)
            val e = ocr(c, store, model, page, Progress({ _, _ -> }, p.cancelled))
            if (pages.size > 1) out.append("— Page ${i + 1} —\n")
            out.append(e.text.trim()).append("\n\n")
        }
        if (total > pages.size) out.append("(Only the first ${pages.size} of $total pages were read.)")
        val id = store.newId()
        return ResultEntry(id, "ocr", "Text from $name", emptyList(), out.toString().trim(), model, System.currentTimeMillis())
    }

    /** OCR as a chat: the picture and GLM-OCR's own instruction ("Text Recognition:"). */
    private fun ocrByChat(c: DeviceClient, model: String, image: String): String {
        val url = if (image.startsWith("data:")) image else "data:image/png;base64,$image"
        val body = JSONObject().put("model", model).put("max_tokens", 4096).put("temperature", 0.0)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", JSONArray()
                .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", url)))
                .put(JSONObject().put("type", "text").put("text", "Text Recognition:")))))
        val r = c.request("POST", "/v1/chat/completions", body, 300)
        if (!r.ok) throw MediaException(r.error())
        return r.json().optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
    }

    private fun ocrDirect(c: DeviceClient, model: String, image: String): String {
        val port = runningPort(c, model)
            ?: throw MediaException("${short(model)} only works over Wi-Fi/LAN. Use PP-OCRv6 on this connection.")
        val host = URL(c.base).host
        val direct = DeviceClient("http://$host:$port", "")
        val name = direct.request("GET", "/v1/models", null, 10).json()
            .optJSONArray("data")?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() } ?: short(model)
        val content = JSONArray()
            .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", image)))
            .put(JSONObject().put("type", "text").put("text", "Text Recognition:"))
        val body = JSONObject().put("model", name).put("temperature", 0).put("max_tokens", 4096)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
        val r = direct.request("POST", "/v1/chat/completions", body, 300)
        if (!r.ok) throw MediaException(r.error())
        return r.json().optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")
            ?: throw MediaException("The OCR model sent no text back.")
    }

    private fun runningPort(c: DeviceClient, model: String): Int? {
        val run = c.request("GET", "/api/v1/models/running", null, 15).json()
        val list = run.optJSONObject("instances")?.optJSONArray("running") ?: return null
        for (i in 0 until list.length()) {
            val r = list.optJSONObject(i) ?: continue
            if (r.optString("model_id") == model) return r.optInt("port").takeIf { it > 0 }
        }
        return null
    }

    /** Describes a picture (or answers a question about it) with a chat model that sees images. */
    fun describe(c: DeviceClient, store: ResultStore, model: String, image: String, question: String, p: Progress): ResultEntry {
        p.update("Looking at the image", null)
        val q = question.ifBlank { "Describe this image in detail." }
        val content = JSONArray()
            .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", image)))
            .put(JSONObject().put("type", "text").put("text", q))
        val body = JSONObject().put("model", model).put("max_tokens", 4096)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
        val r = c.request("POST", "/v1/chat/completions", body, 900)
        if (!r.ok) throw MediaException(r.error())
        val text = r.json().optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")
            ?.withoutThinking()?.trim()
            ?: throw MediaException("The model sent no answer.")
        val id = store.newId()
        return ResultEntry(id, "description", "About the image: ${q.take(50)}", emptyList(), text, model, System.currentTimeMillis())
    }

    // ---------------- voice ----------------

    data class VoiceCaps(
        val clone: Boolean,
        val speakers: List<String>,
        val design: Boolean,
        val instruct: Boolean,
        val languages: List<String>,
    )

    /** What a loaded voice model offers (its /v1/capabilities). */
    fun voiceCaps(c: DeviceClient, model: String): VoiceCaps? {
        val r = c.request("GET", "/v1/capabilities?model=${c.quote(model)}", null, 15)
        if (!r.ok) return null
        val o = r.json().let { it.optJSONObject("data") ?: it }
        fun list(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        return VoiceCaps(
            clone = o.optBoolean("support_voice_clone", true),
            speakers = if (o.optBoolean("support_custom_voice", false)) list("supported_speakers") else emptyList(),
            design = o.optBoolean("support_voice_design", false),
            instruct = o.optBoolean("support_instruct", false),
            languages = list("supported_languages"),
        )
    }

    /** Splits long text at sentence ends into pieces the voice models take (Tiiny Studio: 320 characters). */
    private fun chunks(text: String, max: Int = 320): List<String> {
        val out = ArrayList<String>()
        val sentences = Regex("(?<=[.!?。！？])\\s+|\\n+").split(text.trim()).filter { it.isNotBlank() }
        val cur = StringBuilder()
        for (s in sentences) {
            if (cur.isNotEmpty() && cur.length + s.length + 1 > max) {
                out.add(cur.toString())
                cur.clear()
            }
            var rest = s
            while (rest.length > max) {
                val cut = rest.lastIndexOf(' ', max).takeIf { it > 0 } ?: max
                out.add(rest.substring(0, cut))
                rest = rest.substring(cut).trim()
            }
            if (cur.isNotEmpty()) cur.append(' ')
            cur.append(rest)
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    /**
     * A loaded voice model's own port, if this connection reaches it (2 s check), and the name the model knows itself
     * by (Supertonic wants its own, not the store id); else null.
     */
    private fun speechDirect(c: DeviceClient, model: String): Pair<DeviceClient, String>? = try {
        val run = c.request("GET", "/api/v1/models/running", null, 15, log = false).json()
        val a = run.optJSONObject("instances")?.optJSONArray("running") ?: JSONArray()
        val port = (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            .firstOrNull { it.optString("model_id") == model }?.optInt("port", 0)?.takeIf { it > 0 }
        val host = android.net.Uri.parse(c.base).host
        if (port == null || host == null) null
        else {
            java.net.Socket().use { it.connect(java.net.InetSocketAddress(host, port), 2000) }
            val d = DeviceClient("http://$host:$port", "") // the model's own port takes no key
            val info = d.request("GET", "/v1/models", null, 15, log = false).json()
            val own = info.optJSONObject("model_config")?.optString("id")?.takeIf { it.isNotBlank() && it != "null" }
            d to (own ?: model.substringAfterLast('/'))
        }
    } catch (e: Exception) {
        null
    }

    /**
     * TiinyOS 0.1.60 or newer: its upgrade service v2 answers (404 before). It fixed the voice models' gateway; asked
     * once per Tiiny address.
     */
    fun newTiinyOs(c: DeviceClient): Boolean = newOs.getOrPut(c.base) {
        try {
            c.request("GET", "/upgrade/api/v2/device", null, 10, log = false).ok
        } catch (e: Exception) {
            false
        }
    }

    private val newOs = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /** A loaded model's own port, if this connection reaches it (2 s check); else null. The port takes no key. */
    private fun ownPort(c: DeviceClient, model: String): DeviceClient? = try {
        val run = c.request("GET", "/api/v1/models/running", null, 15, log = false).json()
        val a = run.optJSONObject("instances")?.optJSONArray("running") ?: JSONArray()
        val port = (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            .firstOrNull { it.optString("model_id") == model }?.optInt("port", 0)?.takeIf { it > 0 }
        val host = android.net.Uri.parse(c.base).host
        if (port == null || host == null) null
        else {
            java.net.Socket().use { it.connect(java.net.InetSocketAddress(host, port), 2000) }
            DeviceClient("http://$host:$port", "")
        }
    } catch (e: Exception) {
        null
    }

    /**
     * The text a voice model gets for one piece: ending with sentence punctuation, then a space. Through the gateway
     * several voice models fail more often without it ("How are you." fails, "How are you. " often works); harmless
     * for every model (Tiiny Studio's tts_text).
     */
    private fun ttsText(piece: String): String {
        var t = piece.trimEnd()
        if (t.isBlank()) return piece
        val core = t.trimEnd('"', '\'', '\u201d', '\u2019', ')', ']', '\u00bb', '\u300d', '\u300f')
        if (core.isNotEmpty() && core.last() !in ".!?\u2026\u3002\uff01\uff1f") {
            val ch = core.last()
            val cjk = ch in '\u3040'..'\u30ff' || ch in '\u3400'..'\u9fff' || ch in '\uac00'..'\ud7af' || ch in '\uf900'..'\ufaff'
            t += if (cjk) "\u3002" else "."
        }
        return "$t "
    }

    fun speech(
        c: DeviceClient, store: ResultStore, model: String, text: String,
        speaker: String?, design: String?, refAudio: ByteArray?, refText: String?,
        language: String, instruct: String, p: Progress,
    ): ResultEntry {
        val body = JSONObject().put("model", model).put("response_format", "wav")
        when {
            !speaker.isNullOrBlank() -> body.put("voice", speaker)
            !design.isNullOrBlank() -> body.put("instruct", design)
            refAudio != null -> {
                if (refText.isNullOrBlank()) throw MediaException("Type what's said in the reference clip: cloning needs both.")
                body.put("ref_audio", b64(refAudio)).put("ref_text", refText.trim())
                if (instruct.isNotBlank()) body.put("instruct", instruct.trim())
            }
            // Nothing chosen: the model's own voice (VoxCPM2, say, has no built-in speakers and speaks without one).
        }
        val noVoice = speaker.isNullOrBlank() && design.isNullOrBlank() && refAudio == null
        if (language.isNotBlank()) body.put("language", language)
        val parts = chunks(text)
        val wavs = ArrayList<ByteArray>()
        // Up to TiinyOS 0.1.39, the voice model's own port first, where this connection reaches it (home Wi-Fi or the
        // VPN): through the gateway, MOSS-TTS-Nano, OmniVoice, VoxCPM2, Qwen3-TTS CustomVoice and VibeVoice-Realtime
        // answered 500 for many texts, and for others a WAV missing its last sentence (found by Tiiny Studio). Once the
        // own port fails, the gateway takes the rest. TiinyOS 0.1.60 fixed the gateway: it's used alone there.
        val gatewayFixed = newTiinyOs(c)
        var direct = if (gatewayFixed) null else speechDirect(c, model)
        for ((i, part) in parts.withIndex()) {
            check(p)
            p.update(
                if (parts.size == 1) "Speaking" else "Speaking part ${i + 1} of ${parts.size}",
                if (parts.size > 1) i * 100 / parts.size else null,
            )
            body.put("input", ttsText(part))
            val own = direct
            if (own != null) {
                val r = try {
                    own.first.request("POST", "/v1/audio/speech", JSONObject(body.toString()).put("model", own.second), 3600)
                } catch (e: Exception) {
                    null
                }
                if (r != null && r.ok && r.bytes.size > 12 && String(r.bytes, 0, 4) == "RIFF") {
                    wavs.add(r.bytes)
                    continue
                }
                ApiLog.add("${short(model)}'s own port didn't answer: the rest goes through the gateway", "Create")
                direct = null
            }
            val r = c.request("POST", "/v1/audio/speech", body, 3600)
            if (r.ok && r.bytes.size > 12 && String(r.bytes, 0, 4) == "RIFF") {
                wavs.add(r.bytes)
                continue
            }
            val e = r.error()
            if (e.contains("upstream TTS model failed") && !gatewayFixed) {
                throw MediaException(
                    "${short(model)} failed on the device. Through TiinyOS's gateway several voice models fail on many texts " +
                        "(MOSS-TTS-Nano, OmniVoice, VoxCPM2, Qwen3-TTS CustomVoice, VibeVoice-Realtime). Kokoro-82M and " +
                        "Supertonic-3 work there; or try again on the home Wi-Fi, where the app uses the model's own port.",
                )
            }
            throw MediaException(if (noVoice) "$e (No voice was chosen: if this model has no voice of its own, give it a speaker, a voice description or a clip.)" else e)
        }
        val id = store.newId()
        val file = store.saveFile(id, "speech.wav", Wav.join(wavs))
        return ResultEntry(id, "speech", "Voice: ${text.take(60)}", listOf(file), text, model, System.currentTimeMillis())
    }

    /** A model that writes who said what ([S01], [S02] …), like MOSS-Transcribe-Diarize. */
    fun diarizes(model: String) = model.contains("Diarize", true)

    /**
     * A diarized transcript as lines: "Speaker 1 (0:12): …", a new line at each change of speaker. From the answer's
     * segments when it has them (verbose_json), else from the model's own "[0.11] [S01] text [1.03]" marks.
     */
    fun speakerLines(o: JSONObject, text: String): String {
        fun clock(s: Double) = "%d:%02d".format(java.util.Locale.ROOT, (s / 60).toInt(), (s % 60).toInt())
        val turns = ArrayList<Triple<String, Double, StringBuilder>>()
        fun add(spk: String, at: Double, t: String) {
            if (t.isBlank()) return
            val last = turns.lastOrNull()
            if (last != null && last.first == spk) last.third.append(' ').append(t.trim()) else turns.add(Triple(spk, at, StringBuilder(t.trim())))
        }
        val segs = o.optJSONArray("segments")
        if (segs != null && (0 until segs.length()).any { segs.optJSONObject(it)?.has("speaker") == true }) {
            for (i in 0 until segs.length()) {
                val g = segs.optJSONObject(i) ?: continue
                add(g.optString("speaker").ifBlank { "?" }, g.optDouble("start", 0.0), g.optString("text"))
            }
        } else {
            val mark = Regex("""(?:\[(\d+(?:\.\d+)?)\]\s*)?\[S(\d+)\]\s*([^\[]*)""")
            for (m in mark.findAll(text)) add(m.groupValues[2], m.groupValues[1].toDoubleOrNull() ?: 0.0, m.groupValues[3])
        }
        if (turns.isEmpty()) return text.trim()
        // S01 → Speaker 1, in the order they first speak.
        val names = LinkedHashMap<String, Int>()
        return turns.joinToString("\n\n") { (spk, at, t) ->
            val n = names.getOrPut(spk) { names.size + 1 }
            "Speaker $n (${clock(at)}): $t"
        }
    }

    /** "Language hints are not supported by the selected ASR model; use language=auto" (Parakeet, TiinyOS 1.1.0). */
    internal fun refusesLanguage(error: String) = "language=auto" in error || "Language hints are not supported" in error

    fun transcribe(
        c: DeviceClient, store: ResultStore, model: String, audio: ByteArray, mime: String,
        filename: String, language: String, p: Progress,
    ): ResultEntry {
        if (diarizes(model)) return transcribeSpeakers(c, store, model, audio, mime, filename, language, p)
        val fields = mutableListOf("model" to model, "response_format" to "json")
        if (language.isNotBlank()) fields.add("language" to language)
        // The Tiiny's speech-to-text fails on long audio (past ~90 s): a long 16 kHz WAV goes in ~60 s parts cut at
        // quiet moments, and the texts are joined (as Tiiny Studio does).
        val parts = if (mime.contains("wav")) Wav.asrParts(Wav.forAsr(audio)) else listOf(audio)
        val texts = ArrayList<String>()
        for ((i, part) in parts.withIndex()) {
            check(p)
            p.update(if (parts.size > 1) "Transcribing, part ${i + 1} of ${parts.size}" else "Transcribing", if (parts.size > 1) i * 100 / parts.size else null)
            var r = c.multipart("/v1/audio/transcriptions", fields, listOf(DeviceClient.Part("file", filename, mime, part)), 3600)
            if (!r.ok && refusesLanguage(r.error()) && fields.removeAll { it.first == "language" }) {
                // Parakeet on TiinyOS 1.1.0 takes no language hint: detected by itself, for this and the other parts.
                fields.add("language" to "auto")
                ApiLog.add("${short(model)} takes no language hint: asked again with the language detected by itself", "Create")
                r = c.multipart("/v1/audio/transcriptions", fields, listOf(DeviceClient.Part("file", filename, mime, part)), 3600)
            }
            val text = r.json().opt("text")
            if (!r.ok || text == null) throw MediaException(r.error())
            texts.add(text.toString().trim())
        }
        val id = store.newId()
        return ResultEntry(id, "transcript", "Transcript: ${filename}", emptyList(), texts.filter { it.isNotBlank() }.joinToString(" "), model, System.currentTimeMillis())
    }

    /**
     * Who said what: the whole recording in one piece (cut into parts, the speakers would be numbered anew in each),
     * with segments asked for (verbose_json) and turned into "Speaker 1 (0:12): …" lines.
     */
    private fun transcribeSpeakers(
        c: DeviceClient, store: ResultStore, model: String, audio: ByteArray, mime: String,
        filename: String, language: String, p: Progress,
    ): ResultEntry {
        check(p)
        p.update("Transcribing, with who said what", null)
        val fields = mutableListOf("model" to model, "response_format" to "verbose_json")
        if (language.isNotBlank()) fields.add("language" to language)
        val body = if (mime.contains("wav")) Wav.forAsr(audio) else audio
        var r = c.multipart("/v1/audio/transcriptions", fields, listOf(DeviceClient.Part("file", filename, mime, body)), 3600)
        if (!r.ok && refusesLanguage(r.error()) && fields.removeAll { it.first == "language" }) {
            fields.add("language" to "auto")
            r = c.multipart("/v1/audio/transcriptions", fields, listOf(DeviceClient.Part("file", filename, mime, body)), 3600)
        }
        val o = r.json()
        val text = o.opt("text")?.toString()?.trim()
        val out = if (r.ok && text != null) speakerLines(o, text) else {
            // Refused whole (the Tiiny's speech service has failed on long audio before): in ~60 s parts instead,
            // each with its own speaker numbers, marked, rather than nothing.
            if (!mime.contains("wav")) throw MediaException(r.error())
            ApiLog.add("Who said what: the whole recording was refused (${r.error()}); trying it in parts", "Create")
            val parts = Wav.asrParts(body)
            if (parts.size < 2) throw MediaException(r.error())
            parts.mapIndexed { i, part ->
                check(p)
                p.update("Transcribing, part ${i + 1} of ${parts.size}", i * 100 / parts.size)
                val rp = c.multipart("/v1/audio/transcriptions", fields, listOf(DeviceClient.Part("file", filename, mime, part)), 3600)
                val op = rp.json()
                val tp = op.opt("text")?.toString()?.trim()
                if (!rp.ok || tp == null) throw MediaException(rp.error())
                "— Part ${i + 1} (speakers numbered anew) —\n" + speakerLines(op, tp)
            }.joinToString("\n\n")
        }
        ApiLog.add("Transcript with speakers: ${out.lines().count { it.startsWith("Speaker ") }} turns", "Create")
        val id = store.newId()
        return ResultEntry(id, "transcript", "Who said what: $filename", emptyList(), out, model, System.currentTimeMillis())
    }

    /**
     * A dialogue read by several voices (VibeVoice): "Name: text" lines become "Speaker 1: …" in the order the names
     * first appear (up to 4), sent whole lines at a time so a turn is never split.
     */
    fun dialogue(c: DeviceClient, store: ResultStore, model: String, script: String, language: String, p: Progress): ResultEntry {
        val names = LinkedHashMap<String, Int>()
        val lines = script.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { line ->
            val m = Regex("^([^:]{1,40}):\\s*(.+)$").find(line)
            val who = m?.groupValues?.get(1)?.trim() ?: names.keys.lastOrNull() ?: "A"
            val n = names.getOrPut(who.lowercase()) { names.size + 1 }
            if (n > 4) throw MediaException("Up to 4 people can speak in one dialogue ($who is the fifth).")
            "Speaker $n: ${m?.groupValues?.get(2)?.trim() ?: line}"
        }
        if (lines.isEmpty()) throw MediaException("Write the dialogue: one line per turn, like “Anna: Hello!”.")
        val parts = ArrayList<String>()
        val cur = StringBuilder()
        for (l in lines) {
            if (cur.isNotEmpty() && cur.length + l.length > 2000) { parts.add(cur.toString()); cur.clear() }
            if (cur.isNotEmpty()) cur.append('\n')
            cur.append(l)
        }
        if (cur.isNotEmpty()) parts.add(cur.toString())
        val wavs = ArrayList<ByteArray>()
        for ((i, part) in parts.withIndex()) {
            check(p)
            p.update(if (parts.size == 1) "Speaking the dialogue" else "Speaking part ${i + 1} of ${parts.size}", if (parts.size > 1) i * 100 / parts.size else null)
            val body = JSONObject().put("model", model).put("response_format", "wav").put("input", part)
            if (language.isNotBlank()) body.put("language", language)
            val r = c.request("POST", "/v1/audio/speech", body, 3600)
            if (!r.ok || r.bytes.size < 12 || String(r.bytes, 0, 4) != "RIFF") throw MediaException(r.error())
            wavs.add(r.bytes)
        }
        ApiLog.add("Dialogue: ${names.size} voices, ${lines.size} turns", "Create")
        val id = store.newId()
        val file = store.saveFile(id, "dialogue.wav", Wav.join(wavs))
        return ResultEntry(id, "speech", "Dialogue: ${names.keys.joinToString(", ")}", listOf(file), script, model, System.currentTimeMillis())
    }

    /**
     * A recording said again in another voice (CosyVoice's voice conversion): the words and timing stay, the voice is
     * the saved one's. The Tiiny's way to ask for it isn't documented: the answer is logged whole when it refuses.
     */
    fun convertVoice(c: DeviceClient, store: ResultStore, model: String, source: ByteArray, target: ByteArray, p: Progress): ResultEntry {
        check(p)
        p.update("Changing the voice", null)
        val body = JSONObject().put("model", model).put("response_format", "wav").put("task", "voice_conversion")
            .put("input", "").put("source_audio", b64(source)).put("ref_audio", b64(target))
        val r = c.request("POST", "/v1/audio/speech", body, 3600)
        if (!r.ok || r.bytes.size < 12 || String(r.bytes, 0, 4) != "RIFF") {
            ApiLog.add("Voice change: the Tiiny answered ${r.error()}", "Create", isProblem = true)
            throw MediaException("The Tiiny didn't change the voice: ${r.error()}")
        }
        val id = store.newId()
        val file = store.saveFile(id, "voice-changed.wav", r.bytes)
        return ResultEntry(id, "speech", "Voice changed", listOf(file), "", model, System.currentTimeMillis())
    }

    // ---------------- music ----------------

    fun loop(
        c: DeviceClient, store: ResultStore, model: String, prompt: String, seconds: Double,
        steps: Int, cfg: Double, seed: Long, p: Progress,
    ): ResultEntry {
        p.update("Generating the loop", null)
        val config = JSONObject().put("seconds_total", seconds).put("steps", steps).put("cfg_scale", cfg).put("seed", seed)
        val r = c.request("POST", "/v1/music/generate/wav", JSONObject().put("model", model).put("prompt", prompt).put("config", config), 3600)
        if (!r.ok || r.bytes.size < 12 || String(r.bytes, 0, 4) != "RIFF") throw MediaException(r.error())
        val id = store.newId()
        val file = store.saveFile(id, "loop.wav", r.bytes)
        return ResultEntry(id, "loop", "Loop: ${prompt.take(60)}", listOf(file), prompt, model, System.currentTimeMillis())
    }

    /** What the song model is, from /v1/music/info: SongGeneration (preview, resume) or a plain one (AceStep, YuE2). */
    data class SongInfo(
        val known: Boolean,
        val plain: Boolean,
        val ace: Boolean,
        val yue: Boolean,
        val steps: Double?,
        val temperature: Double?,
        val topK: Double?,
        val topP: Double?,
        val maxSteps: Int?,
        val maxSeconds: Int,
        val secsPerSec: Double?,
        /** Takes a style reference: a clip of music whose feel the song borrows (SongGeneration, AceStep; not YuE2). */
        val styleRef: Boolean = false,
    )

    fun songInfo(c: DeviceClient, model: String): SongInfo {
        val r = try {
            c.request("GET", "/v1/music/info?model=${c.quote(model)}", null, 15)
        } catch (e: Exception) {
            null
        }
        val o = if (r?.ok == true) r.json() else JSONObject()
        val svc = o.optString("service_name")
        val d = o.optJSONObject("default_config") ?: JSONObject()
        val mi = o.optJSONObject("model_info")?.optJSONObject("model") ?: JSONObject()
        fun num(k: String) = if (d.has(k) && !d.isNull(k)) d.optDouble(k).takeIf { !it.isNaN() } else null
        val plain = if (svc.isNotEmpty()) !svc.startsWith("SongGeneration") else model.startsWith("ACE-Step/")
        val dur = mi.optInt("codec_llm_duration", 0)
        return SongInfo(
            known = svc.isNotEmpty(),
            plain = plain,
            ace = svc.startsWith("AceStep") || (svc.isEmpty() && plain),
            yue = if (svc.isNotEmpty()) svc.startsWith("YuE") else model.contains("YuE", true),
            steps = num("steps"), temperature = num("temperature"), topK = num("top_k"), topP = num("top_p"),
            maxSteps = mi.optInt("max_decoder_steps", 0).takeIf { it > 0 },
            maxSeconds = if (dur > 0) dur else 270,
            secsPerSec = when {
                svc.startsWith("YuE") -> 10.5
                svc.startsWith("AceStep") -> 1.5
                else -> null
            },
            styleRef = mi.optJSONArray("supported_prompt_sources")?.let { a -> (0 until a.length()).any { a.optString(it) == "reference_audio_base64" } } == true,
        )
    }

    /** A made song, and the device's session id when it was a preview that can be continued. */
    class SongOut(val entry: ResultEntry, val session: String?)

    /**
     * A song, as Tiiny Studio composes it over the gateway: plain models (AceStep, YuE2) through /v1/music/generate;
     * SongGeneration as an 8-second preview, a preview of the asked length, preview + resume for full length (4 min
     * and more), or the resume of an earlier preview. `config` holds caption, generation_type, lyrics, seed and any
     * of steps, temperature, top_k, top_p and ace_step.
     */
    fun song(
        c: DeviceClient, store: ResultStore, model: String, config: JSONObject, seconds: Int,
        preview: Boolean, resume: String?, p: Progress,
    ): SongOut {
        val q = c.quote(model)
        val plain = songInfo(c, model).plain
        val caption = config.optString("caption")
        val lyrics = config.optString("lyrics")
        // SongGeneration on its own port: a complete song of exactly the asked length, with its separate tracks.
        // Through the gateway alone (its port unreachable) it can only make the opening of a full-length arrangement.
        val direct = if (!plain && !preview && resume == null) ownPort(c, model) else null
        // Separate tracks need the model's own port; over the gateway the song comes as one mix.
        if (direct == null && config.optString("generation_type") == "separate") config.put("generation_type", "mixed")

        // Show the device's own progress while the long request runs.
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        val watcher = Thread {
            while (!done.get()) {
                try {
                    Thread.sleep(3_000)
                    if (done.get()) break
                    val r = direct?.request("GET", "/v1/sessions", null, 5, log = false)
                        ?: c.request("GET", "/v1/music/sessions?model=$q", null, 5, log = false)
                    val list = r.json().optJSONArray("sessions") ?: continue
                    var best = 0.0
                    for (i in 0 until list.length()) {
                        val s = list.optJSONObject(i) ?: continue
                        if (s.optString("status") in setOf("completed", "failed", "cancelled")) continue
                        best = maxOf(best, s.optDouble("progress", 0.0))
                    }
                    if (best > 0) p.update("Composing", minOf(99, (best * 100).toInt()))
                } catch (e: Exception) {
                }
            }
        }
        watcher.isDaemon = true
        watcher.start()
        fun post(path: String, cfg: JSONObject, session: String? = null): Reply {
            val body = JSONObject().put("model", model).put("config", cfg)
            if (session != null) body.put("session_id", session)
            return c.request("POST", "/v1/music/generate$path", body, 3600)
        }
        var previewSession: String? = null
        val r: Reply = try {
            when {
                direct != null -> {
                    p.update("Composing", null)
                    direct.request("POST", "/v1/generate", JSONObject().put("config", JSONObject(config.toString()).put("seconds_total", seconds)), 3600)
                }
                plain -> {
                    p.update("Composing", null)
                    post("", JSONObject(config.toString()).put("seconds_total", if (preview) 8 else seconds))
                }
                resume != null -> {
                    p.update("Composing the full song (this takes a while)", null)
                    post("/resume", config, resume)
                }
                preview -> {
                    p.update("Composing an 8-second preview", null)
                    post("/preview", JSONObject(config.toString()).put("preview_seconds", 8)).also { r1 ->
                        previewSession = r1.json().optString("session_id").takeIf { it.isNotBlank() && it != "null" }
                    }
                }
                seconds >= 240 -> {
                    p.update("Composing the opening", null)
                    val r1 = post("/preview", JSONObject(config.toString()).put("preview_seconds", 8))
                    val sid = r1.json().optString("session_id")
                    if (!r1.ok || sid.isBlank() || sid == "null") r1
                    else {
                        check(p)
                        p.update("Composing the full song (this takes a while)", null)
                        post("/resume", config, sid)
                    }
                }
                else -> {
                    p.update("Composing", null)
                    post("/preview", JSONObject(config.toString()).put("preview_seconds", seconds))
                }
            }
        } finally {
            done.set(true)
        }
        val res = r.json()
        val audio = res.optString("audio_data")
        val bytes: ByteArray = when {
            r.ok && audio.isNotEmpty() && audio != "null" -> unb64(audio)
            r.ok && res.optString("session_id").isNotBlank() -> {
                val dl = c.request("GET", "/v1/music/sessions/${c.quote(res.optString("session_id"))}/download?format=mp3", null, 120)
                if (!dl.ok || dl.bytes.size < 1000) throw MediaException("The song was made but couldn't be downloaded.")
                dl.bytes
            }
            else -> throw MediaException(r.error())
        }
        val ext = if (bytes.size > 4 && String(bytes, 0, 4) == "RIFF") "wav" else "mp3"
        val id = store.newId()
        val file = store.saveFile(id, "song.$ext", bytes)
        val files = arrayListOf(file)
        if (direct != null) {
            // The separate tracks (vocals, backing), each its own file; "mixed" is the song itself.
            res.optJSONObject("audio_outputs")?.let { outs ->
                for (name in outs.keys()) {
                    val data = outs.optString(name)
                    if (name.lowercase() == "mixed" || data.length < 1000) continue
                    try {
                        val b = unb64(data)
                        val e2 = if (b.size > 4 && String(b, 0, 4) == "RIFF") "wav" else "mp3"
                        files.add(store.saveFile(id, "song-${name.lowercase().replace(Regex("[^a-z0-9]+"), "_")}.$e2", b))
                    } catch (e: Exception) {
                    }
                }
            }
        }
        val kindLabel = when {
            preview && !plain -> "Song preview"
            resume != null -> "Song (full)"
            else -> "Song"
        }
        val text = buildString {
            append(caption)
            append(" · ")
            append(mapOf("bgm" to "instrumental", "vocal" to "vocals only", "separate" to "with vocals, separate tracks").getOrDefault(config.optString("generation_type"), "with vocals"))
            if (lyrics.isNotBlank()) append("\n\n").append(lyrics)
        }
        val entry = ResultEntry(id, "song", "$kindLabel: ${caption.take(60)}", files, text, model, System.currentTimeMillis())
        return SongOut(entry, if (preview && !plain) previewSession else null)
    }

    // ---------------- helpers: a chat model writes tags or lyrics ----------------

    /** One short answer from a chat model, with thinking off where it can be switched off. */
    fun chatOnce(c: DeviceClient, model: String, system: String, user: String, maxTokens: Int, timeoutSec: Int = 600): String {
        val mode = thinkingMode(c, model)
        // A model that always thinks (gpt-oss) spends tokens on that first, from the same budget: without room for
        // it, a short answer (a chat title) came back empty.
        val budget = if (mode == "always") maxTokens + 1024 else maxTokens
        val body = JSONObject().put("model", model).put("max_tokens", budget).put("stream", false)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", system))
                .put(JSONObject().put("role", "user").put("content", user)))
        thinking(body, mode, on = false)
        val r = c.request("POST", "/v1/chat/completions", body, timeoutSec)
        if (!r.ok) throw MediaException(r.error())
        val text = r.json().optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content") ?: ""
        val out = text.withoutThinking().trim()
            .replace(Regex("^```\\w*\\n?|\\n?```$"), "").trim()
            .trim('"', '“', '”').trim()
        if (out.isEmpty()) throw MediaException("The chat model sent an empty answer. Try again.")
        return out
    }

    const val PROMPT_SYSTEM = "You improve prompts for a text-to-image model. Rewrite the user's idea as one vivid, concrete prompt: " +
        "subject, setting, composition, lighting, style, mood. Keep everything the user asked for and invent nothing " +
        "that contradicts it. Under 80 words. Reply with the prompt only: no preamble, no quotes, no lists."

    const val EDIT_SYSTEM = "You improve instructions for an image-editing model that changes an existing picture. Rewrite the user's " +
        "request as one clear, specific edit instruction: say exactly what to change and what must stay the same " +
        "(subject, pose, framing, style). Under 60 words. Reply with the instruction only: no preamble, no quotes."

    const val LYRICS_SYSTEM = "You write song lyrics for a singing model. Use only these section tags, each alone on its own line: " +
        "[verse], [chorus], [bridge]. Under each tag write 2-4 short singable lines, one per line, then a blank line " +
        "before the next tag. Repeat the chorus word for word. No title, no notes, no other markup, no blank lines " +
        "inside a section. Reply with the lyrics only."

    const val TAGS_SYSTEM = "You write prompts for Foundation-1, a model that makes instrument loops from comma-separated tags. Turn the " +
        "user's description into tags: first exactly one instrument, then 1-3 character tags, 1-2 phrase tags and 0-2 " +
        "effect tags. Prefer tags from the vocabulary given; never mention drums, tempo, bars or key. Reply with one " +
        "line of comma-separated tags only."

    /** Tidies a model's lyrics to [verse]/[chorus]/[bridge] sections (Tiiny Studio's clean_lyrics). */
    fun cleanLyrics(text: String): String {
        val tag = Regex("(?i)^\\[?\\s*(verse|chorus|bridge|intro|outro|pre-chorus|hook)(?:\\s*\\d+)?\\s*\\]?\\s*:?$")
        val out = ArrayList<String>()
        for (raw in text.lines()) {
            val line = raw.trim().trim('*', '_', '#').trim()
            val m = tag.find(line)
            if (m != null) {
                val t = when (val k = m.groupValues[1].lowercase()) {
                    "pre-chorus" -> "verse"
                    "hook" -> "chorus"
                    else -> k
                }
                if (out.isNotEmpty()) out.add("")
                out.add("[$t]")
            } else if (line.isNotEmpty() && out.isNotEmpty()) {
                out.add(line)
            }
        }
        val joined = out.joinToString("\n")
        if (!Regex("\\[(verse|chorus)\\]").containsMatchIn(joined)) {
            throw MediaException("The model didn't return lyrics with [verse]/[chorus] sections. Try again.")
        }
        return joined.replace(Regex("\\[(intro|outro)\\]\\n(?=\\n|$)"), "").trim()
    }

    // ---------------- text models ----------------

    /** Embeds several texts and shows how similar they are to each other (cosine similarity, 1 = same meaning). */
    fun embeddings(c: DeviceClient, store: ResultStore, model: String, texts: List<String>, p: Progress): ResultEntry {
        p.update("Embedding ${texts.size} texts", null)
        val r = c.request("POST", "/v1/embeddings", JSONObject().put("model", model).put("input", JSONArray(texts)), 600)
        val data = r.json().optJSONArray("data")
        if (!r.ok || data == null || data.length() != texts.size) throw MediaException(r.error())
        val vecs = (0 until data.length()).map { i ->
            val o = data.getJSONObject(i)
            val e = o.getJSONArray("embedding")
            o.optInt("index", i) to DoubleArray(e.length()) { e.getDouble(it) }
        }.sortedBy { it.first }.map { it.second }
        fun cos(a: DoubleArray, b: DoubleArray): Double {
            var dot = 0.0
            var na = 0.0
            var nb = 0.0
            for (k in a.indices) {
                dot += a[k] * b[k]
                na += a[k] * a[k]
                nb += b[k] * b[k]
            }
            return if (na == 0.0 || nb == 0.0) 0.0 else dot / Math.sqrt(na * nb)
        }
        val pairs = ArrayList<Triple<Int, Int, Double>>()
        for (i in vecs.indices) for (j in i + 1 until vecs.size) pairs.add(Triple(i, j, cos(vecs[i], vecs[j])))
        pairs.sortByDescending { it.third }
        val text = buildString {
            append("Vectors with ${vecs.firstOrNull()?.size ?: 0} dimensions.\n\n")
            texts.forEachIndexed { i, t -> append("${i + 1}. ${t.take(120)}\n") }
            append("\nSimilarity, most alike first (1.00 = same meaning):\n")
            for ((i, j, v) in pairs) append("${i + 1} ↔ ${j + 1}: ${"%.3f".format(v)}\n")
        }
        val id = store.newId()
        return ResultEntry(id, "embedding", "Compared ${texts.size} texts", emptyList(), text.trim(), model, System.currentTimeMillis())
    }

    /** Ranks documents by how well they answer a query. */
    fun rerank(c: DeviceClient, store: ResultStore, model: String, query: String, docs: List<String>, p: Progress): ResultEntry {
        p.update("Ranking ${docs.size} documents", null)
        val r = c.request(
            "POST", "/v1/rerank",
            JSONObject().put("model", model).put("query", query).put("documents", JSONArray(docs)), 600,
        )
        val o = r.json()
        val list = o.optJSONArray("results") ?: o.optJSONArray("data")
        if (!r.ok || list == null) throw MediaException(r.error())
        val ranked = (0 until list.length()).mapNotNull { i ->
            val e = list.optJSONObject(i) ?: return@mapNotNull null
            val idx = e.optInt("index", i)
            val score = when {
                e.has("relevance_score") -> e.optDouble("relevance_score")
                else -> e.optDouble("score", Double.NaN)
            }
            idx to score
        }.sortedByDescending { if (it.second.isNaN()) Double.NEGATIVE_INFINITY else it.second }
        val text = buildString {
            append("Query: $query\n\nMost relevant first:\n")
            ranked.forEachIndexed { rank, (idx, score) ->
                val doc = docs.getOrNull(idx) ?: "?"
                val sc = if (score.isNaN()) "" else " (score ${"%.3f".format(score)})"
                append("${rank + 1}. ${doc.take(160)}$sc\n")
            }
        }
        val id = store.newId()
        return ResultEntry(id, "rerank", "Ranked: ${query.take(50)}", emptyList(), text.trim(), model, System.currentTimeMillis())
    }

    /** One typed question for a Text Classification (Jev / System One) model. */
    data class Question(val type: String, val instructions: String, val options: List<String>)

    /**
     * Asks a classification model typed questions about a text (POST /v1/systemone): yes/no ("noul"),
     * pick one ("choice") or a score on a scale ("score"). The answers are probabilities, not generated text.
     */
    fun classify(c: DeviceClient, store: ResultStore, model: String, state: String, questions: List<Question>, p: Progress): ResultEntry {
        p.update("Classifying", null)
        val qs = JSONObject()
        questions.forEachIndexed { i, q ->
            val o = JSONObject().put("type", q.type).put("instructions", q.instructions)
            when (q.type) {
                "choice" -> {
                    val crit = JSONObject()
                    for (opt in q.options) {
                        val name = opt.substringBefore(':').trim()
                        if (name.isNotEmpty()) crit.put(name, opt.substringAfter(':', name).trim())
                    }
                    o.put("criteria", crit)
                }
                "score" -> o.put("criteria", JSONArray(q.options))
            }
            qs.put("q${i + 1}", o)
        }
        val r = c.request("POST", "/v1/systemone", JSONObject().put("model", model).put("state", state).put("questions", qs), 600)
        val answers = r.json().optJSONObject("answers")
        if (!r.ok || answers == null) throw MediaException(r.error())
        fun pct(v: Double) = "${Math.round(v * 100)}%"
        val text = buildString {
            questions.forEachIndexed { i, q ->
                val a = answers.optJSONObject("q${i + 1}") ?: JSONObject()
                append("${i + 1}. ${q.instructions}\n")
                when (q.type) {
                    "noul" -> {
                        val yes = a.optDouble("noul", Double.NaN)
                        append(if (yes.isNaN()) "   (no answer)\n" else "   ${if (yes >= 0.5) "Yes" else "No"} (yes: ${pct(yes)})\n")
                    }
                    "choice" -> {
                        append("   ${a.optString("choice")}")
                        if (a.has("confidence")) append(" (${pct(a.optDouble("confidence"))})")
                        append("\n")
                        a.optJSONObject("probabilities")?.let { pr ->
                            pr.keys().asSequence().map { it to pr.optDouble(it) }.sortedByDescending { it.second }
                                .forEach { (k, v) -> append("   · $k: ${pct(v)}\n") }
                        }
                    }
                    else -> {
                        val sc = a.optDouble("score", Double.NaN)
                        val levels = q.options
                        val nearest = if (sc.isNaN()) null else levels.getOrNull(Math.round(sc).toInt())
                        append("   ${if (sc.isNaN()) "(no answer)" else "%.2f".format(sc)}${nearest?.let { " ≈ $it" } ?: ""}\n")
                    }
                }
            }
        }
        val id = store.newId()
        return ResultEntry(id, "classification", "Classified: ${state.take(50)}", emptyList(), text.trim(), model, System.currentTimeMillis())
    }

    // ---------------- video ----------------

    data class VideoInfo(val canvases: List<String>, val steps: List<Int>, val defaultSteps: Int, val fps: Int, val audio: Boolean)

    fun videoInfo(c: DeviceClient, model: String): VideoInfo? {
        val r = c.request("GET", "/v1/video/info?model=${c.quote(model)}", null, 15)
        if (!r.ok) return null
        val o = r.json().let { it.optJSONObject("data") ?: it }
        val canv = o.optJSONArray("canvases")?.let { a ->
            (0 until a.length()).mapNotNull {
                when (val v = a.opt(it)) {
                    is String -> v
                    is JSONObject -> v.optString("size").takeIf { s -> s.isNotBlank() }
                        ?: "${v.optInt("width")}x${v.optInt("height")}"
                    else -> null
                }
            }
        } ?: emptyList()
        val steps = o.optJSONArray("step_options")?.let { a -> (0 until a.length()).map { a.optInt(it) } } ?: emptyList()
        return VideoInfo(canv, steps, o.optInt("default_steps", 7), o.optInt("fps", 24), o.has("audio") || !o.has("fps"))
    }

    private fun explainVideo(e: String) = when {
        e.contains("Weight installation failed") ->
            "The Tiiny couldn't fit the video model next to the other loaded models. Unload the others, then try again. (Tiiny: $e)"
        e.contains("exceeded the gateway time limit") || e.contains("GENERATION_TIMEOUT") ->
            "The Tiiny stopped this video at its 1-hour limit. Try 480p, fewer steps or fewer seconds. (Tiiny: $e)"
        else -> e
    }

    /** Starts a clip and returns the device's id for it. */
    /** The video request, the same on the phone and for the night shift. */
    fun videoBody(model: String, prompt: String, size: String, seconds: Int, steps: Int?, seed: Long?, image: String?): JSONObject {
        val body = JSONObject().put("model", model)
            .put("prompt", prompt.ifBlank { "Bring this picture to life" })
            .put("size", size).put("seconds", seconds.toString())
        steps?.let { body.put("steps", it) } // none: the model's own default
        seed?.let { body.put("seed", it) }
        if (image != null) body.put("image", image)
        return body
    }

    fun videoStart(
        c: DeviceClient, model: String, prompt: String, size: String, seconds: Int,
        steps: Int?, seed: Long?, image: String?,
    ): String {
        val r = c.request("POST", "/v1/videos", videoBody(model, prompt, size, seconds, steps, seed, image), 120)
        if (r.code >= 300) throw MediaException(explainVideo(r.error()))
        return r.json().optString("id").takeIf { it.isNotBlank() } ?: throw MediaException("The Tiiny didn't start the clip.")
    }

    /** Waits for a clip, downloads it and deletes it from the device. Also used to pick up a clip after a restart. */
    fun videoFinish(
        c: DeviceClient, store: ResultStore, model: String, vid: String, title: String, job: RemoteJob, p: Progress,
        details: String = "", startedAt: Long = 0,
    ): ResultEntry {
        val path = "/v1/videos/${c.quote(vid)}"
        job.cancelPath = "DELETE" to path
        var lost = 0
        var last = JSONObject()
        while (true) {
            Thread.sleep(3_000)
            check(p)
            val r = try {
                c.request("GET", path, null, 30, log = false) // every 3 s for up to an hour: only failures are logged
            } catch (e: MediaException) {
                null
            }
            if (r != null && r.code == 404) throw MediaException("The Tiiny no longer has this clip (it keeps clips for an hour).")
            // Parsed once per poll; an answer that isn't JSON (a proxy's error page) counts as no answer.
            val o = if (r != null && r.code < 500) r.json() else null
            val st = o?.optString("status").orEmpty()
            if (st in setOf("completed", "failed", "cancelled")) {
                last = o!!
                break
            }
            lost = if (st.isEmpty()) lost + 1 else 0
            if (lost >= 100) throw MediaException("Lost the Tiiny while it rendered this video.")
            if (lost > 0) {
                p.update("No answer from the Tiiny yet (it's usually just busy). Still waiting…", null)
                continue
            }
            val pct = o!!.optDouble("progress", 0.0).toInt()
            p.update(if (st == "in_progress") "Rendering" else "Waiting in the device queue", pct)
        }
        job.cancelPath = null
        if (last.optString("status") != "completed") {
            val e = last.opt("error")
            val msg = when (e) {
                is JSONObject -> e.optString("message").ifBlank { e.toString() }
                is String -> e
                else -> last.optString("status")
            }
            throw MediaException(explainVideo(msg))
        }
        p.update("Downloading", 100)
        var got: Reply? = null
        for (i in 0 until 5) {
            got = try {
                c.request("GET", "$path/content", null, 600)
            } catch (e: MediaException) {
                null
            }
            if (got != null && (got.ok || got.code in 1..499)) break
            Thread.sleep(3_000)
        }
        if (got == null || !got.ok || got.bytes.isEmpty()) throw MediaException("Couldn't fetch the video: ${got?.error() ?: "no answer"}")
        val id = store.newId()
        val file = store.saveFile(id, "video.mp4", got.bytes)
        try {
            c.request("DELETE", path, null, 30) // the device keeps it an hour otherwise
        } catch (e: Exception) {
        }
        val took = if (startedAt > 0) "Took ${fmtDuration((System.currentTimeMillis() - startedAt) / 1000)} to render" else "Saved from the Tiiny after it finished"
        return ResultEntry(id, "video", title, listOf(file), listOf(took, details).filter { it.isNotBlank() }.joinToString(" · "), model, System.currentTimeMillis())
    }

    // ---------------- 3D ----------------

    private fun stageInputs(stage: String) = when (stage) {
        "background", "shape" -> listOf("image")
        "simplify" -> listOf("mesh")
        "texture" -> listOf("image", "mesh")
        else -> listOf("material_artifact", "mesh_glb")
    }

    private fun stageField(input: String) = when (input) {
        "material_artifact" -> "material"
        "mesh_glb" -> "mesh"
        else -> input
    }

    private fun weight(stage: String) = when (stage) {
        "shape" -> 45.0
        "texture" -> 42.0
        "simplify" -> 3.0
        else -> 5.0
    }

    private class Artifact(val name: String, val data: ByteArray, val mime: String)

    /** What a loaded 3D model offers (its /v1/3d/capabilities); Hunyuan3D's options when it doesn't say. */
    data class MeshCaps(
        val family: String,
        val known: Boolean,
        val stages: List<String>,
        /** (value, label, hint) of the geometry details it accepts: draft / standard / high */
        val precisions: List<Triple<String, String, String>>,
        val qualities: List<String>,
        val assetQualities: List<String>,
    ) {
        val simplify get() = "simplify" in stages
        val texture get() = "texture" in stages && "export" in stages
    }

    fun meshCaps(c: DeviceClient, model: String): MeshCaps {
        val o = try {
            c.request("GET", "/v1/3d/capabilities?model=${c.quote(model)}", null, 30).json().optJSONObject("data")
        } catch (e: Exception) {
            null
        } ?: JSONObject()
        fun list(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) } }
        val op = o.optJSONObject("output_precisions")
        val precisions = listOf("draft" to "Draft", "standard" to "Standard", "high" to "High").mapNotNull { (v, label) ->
            if (op == null) {
                Triple(v, label, mapOf("draft" to "192", "standard" to "288", "high" to "384").getValue(v))
            } else {
                val e = op.optJSONObject(v) ?: return@mapNotNull null
                val eff = e.optString("effective")
                if (eff.isNotBlank() && eff != "null" && eff != v) return@mapNotNull null // TRELLIS.2: its draft is standard
                val hint = e.opt("octree_resolution")?.toString() ?: e.opt("pipeline_type")?.toString() ?: ""
                Triple(v, label, hint)
            }
        }
        return MeshCaps(
            family = o.optString("model").takeIf { it.isNotBlank() && it != "null" } ?: "hunyuan3d",
            known = o.has("model"),
            stages = list("stages") ?: listOf("background", "shape", "simplify", "texture", "export"),
            precisions = precisions,
            qualities = list("inference_qualities")?.filter { it in setOf("fast", "balance", "quality") } ?: listOf("fast", "balance", "quality"),
            assetQualities = list("asset_qualities") ?: emptyList(),
        )
    }

    /** Tiiny Studio's time estimate for a 3D model, in seconds (measured on TiinyOS 0.1.38). */
    fun meshEstimate(caps: MeshCaps, precision: String, quality: String, faces: Int, textured: Boolean, cutoutSecs: Int): Double {
        val qm = mapOf("fast" to 0.75, "balance" to 1.0, "quality" to 1.5)[quality] ?: 1.0
        val pm = mapOf("draft" to 1.0, "standard" to 1.75, "high" to 3.35)[precision] ?: 1.0
        val simp = faces > 0 && caps.simplify
        val tex = textured && caps.texture
        return if (caps.family == "trellis2") {
            cutoutSecs + 200 * (if (precision == "high") 2 else 1) * qm + (if (simp) 20 else 0) + (if (tex) 100 * qm + 45 else 0.0)
        } else {
            cutoutSecs + 205 * pm * qm + (if (simp) 6 else 0) + (if (tex) 230 * qm + 60 else 0.0)
        }
    }

    data class MeshOptions(
        val precision: String,
        val quality: String,
        val assetQuality: String?,
        /** 0 = keep every polygon (no simplify stage) */
        val faces: Int,
        val textured: Boolean,
        val seed: Long?,
        /** An image model that puts the subject on a transparent background first, or null. */
        val cutoutModel: String?,
        val cutoutSize: String,
    )

    private const val CUTOUT_PROMPT = "Extract the main subject from this photo onto a transparent background. Keep the subject exactly the same: " +
        "shape, colours, details. Remove everything else. The image has an alpha channel and a transparent background."

    /**
     * The picture a 3D model gets (Tiiny Studio's prep_for_3d). The models take every pixel that isn't fully
     * transparent as part of the subject, and a cut-out leaves faint noise over the background: a flat card or a big
     * floor came out. So nearly see-through pixels (alpha < 32) become fully transparent white, and a picture with
     * see-through parts has its subject cropped and centred on a square it fills to about 95%. Opaque pictures (and
     * anything that isn't a PNG) stay as they are.
     */
    private fun prepFor3d(png: ByteArray): ByteArray {
        if (png.size < 8 || png[1] != 'P'.code.toByte() || png[2] != 'N'.code.toByte()) return png
        val bmp = android.graphics.BitmapFactory.decodeByteArray(png, 0, png.size) ?: return png
        if (!bmp.hasAlpha()) return png
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        var clear = false
        var x0 = w
        var y0 = h
        var x1 = -1
        var y1 = -1
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if ((px[i] ushr 24) < 32) {
                px[i] = 0x00FFFFFF
                clear = true
            } else {
                if (x < x0) x0 = x
                if (x > x1) x1 = x
                if (y < y0) y0 = y
                if (y > y1) y1 = y
            }
        }
        if (!clear || x1 < 0) return png // opaque, or nothing solid at all
        val bw = x1 - x0 + 1
        val bh = y1 - y0 + 1
        val side = (maxOf(bw, bh) * 100 + 94) / 95
        val out = android.graphics.Bitmap.createBitmap(side, side, android.graphics.Bitmap.Config.ARGB_8888)
        out.eraseColor(0x00FFFFFF)
        out.setPixels(px, y0 * w + x0, w, (side - bw) / 2, (side - bh) / 2, bw, bh)
        val bos = java.io.ByteArrayOutputStream()
        out.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, bos)
        return bos.toByteArray()
    }

    /**
     * A 3D model from one picture, like Tiiny Studio's mesh tool: optional cut-out, then shape, optional simplify
     * (polygon budget), optional texture and export.
     */
    fun mesh(
        c: DeviceClient, store: ResultStore, model: String, image: ByteArray, imageMime: String,
        opts: MeshOptions, job: RemoteJob, p: Progress,
    ): ResultEntry {
        val started = System.currentTimeMillis()
        var source = image
        var sourceMime = imageMime
        if (opts.cutoutModel != null) {
            p.update("Cutting out the subject", null)
            val uri = "data:$imageMime;base64," + b64(image)
            val unloaded = makeRoom(c, opts.cutoutModel, p)
            val cut = try {
                this.image(c, store, opts.cutoutModel, CUTOUT_PROMPT, "", opts.cutoutSize, null, null, listOf(uri), p)
            } finally {
                putBack(c, opts.cutoutModel, unloaded, p)
            }
            val f = store.file(cut.mainFile!!)
            source = prepFor3d(f.readBytes())
            sourceMime = "image/png"
            f.delete() // the cut-out is only a step on the way, not a result of its own
            makeRoom(c, model, p) // the 3D model may have made way for the image model
        }
        // A picture that's already transparent gets the same clean-up and centring as a cut-out.
        if (opts.cutoutModel == null && sourceMime == "image/png") source = prepFor3d(source)
        val q = "?model=${c.quote(model)}"
        val caps = c.request("GET", "/v1/3d/capabilities$q", null, 30).json().let { it.optJSONObject("data") ?: JSONObject() }
        val plan = mutableListOf("shape")
        if (opts.faces > 0) plan += "simplify"
        if (opts.textured) plan += listOf("texture", "export")
        caps.optJSONArray("stages")?.let { st ->
            val offered = (0 until st.length()).map { st.optString(it) }.toSet()
            if (offered.isNotEmpty()) plan.retainAll { it in offered }
        }
        if (plan.isEmpty()) throw MediaException("This 3D model offers no shape stage.")
        val useRefs = caps.optBoolean("input_refs", false)
        val refs = JSONObject()
        val have = HashMap<String, Artifact>()
        have["image"] = Artifact(if (sourceMime == "image/png") "input.png" else "input.jpg", source, sourceMime)
        val total = plan.sumOf { weight(it) }
        var done = 0.0
        val last = plan.last()

        for (stage in plan) {
            check(p)
            val params = JSONObject()
            when (stage) {
                "simplify" -> params.put("target_faces", opts.faces)
                "background" -> {}
                else -> {
                    params.put("output_precision", opts.precision).put("inference_quality", opts.quality)
                    opts.assetQuality?.let { params.put("asset_quality", it) }
                    opts.seed?.let { params.put("seed", it) }
                }
            }
            caps.optJSONObject("stage_specs")?.optJSONObject(stage)?.let { spec ->
                val listed = HashSet<String>()
                spec.optJSONObject("params")?.keys()?.forEach { listed.add(it) }
                spec.optJSONArray("controls")?.let { a -> for (i in 0 until a.length()) listed.add(a.optString(i)) }
                params.keys().asSequence().toList().forEach { if (it !in listed) params.remove(it) }
            }
            val names = caps.optJSONObject("inputs")?.optJSONArray(stage)
                ?.let { a -> (0 until a.length()).map { a.optString(it) } }
                ?.takeIf { it.isNotEmpty() } ?: stageInputs(stage)
            val files = ArrayList<DeviceClient.Part>()
            val inrefs = JSONObject()
            for (name in names) {
                val field = stageField(name)
                val ref = refs.optJSONObject(name)
                if (useRefs && ref != null) inrefs.put(name, ref)
                else have[name]?.let { a -> if (files.none { it.field == field }) files.add(DeviceClient.Part(field, a.name, a.mime, a.data)) }
            }
            val fields = mutableListOf("stage" to stage, "params" to params.toString())
            if (inrefs.length() > 0) fields.add("input_refs" to inrefs.toString())
            val r = c.multipart("/v1/3d/tasks$q", fields, files, 3600)
            if (r.code >= 300) throw MediaException("$stage: ${r.error()}")
            val tid = r.json().optJSONObject("data")?.opt("task_id")?.toString()
                ?: throw MediaException("$stage: the Tiiny didn't start the task.")
            val tq = "/v1/3d/tasks/${c.quote(tid)}"
            job.cancelPath = "POST" to "$tq/cancel$q"
            var silent = 0
            var d = JSONObject()
            while (true) {
                Thread.sleep(2_000)
                check(p)
                val st = try {
                    c.request("GET", "$tq$q", null, 30, log = false) // every 2 s: only failures are logged
                } catch (e: MediaException) {
                    null
                }
                if (st == null || st.code >= 500) {
                    if (++silent >= 150) throw MediaException("$stage: lost the Tiiny while it worked on this task")
                    p.update("No answer from the Tiiny yet (it's usually just busy). Still waiting…", null)
                    continue
                }
                d = st.json().optJSONObject("data") ?: JSONObject()
                val pct = d.optDouble("progress", 0.0)
                val status = d.optString("status")
                val shown = d.optString("message").takeIf { it.isNotBlank() && it != "null" } ?: status
                p.update(
                    "${stage.replaceFirstChar { it.uppercase() }}: $shown",
                    ((done + weight(stage) * pct / 100.0) / total * 100).toInt(),
                )
                if (status in setOf("completed", "failed", "cancelled", "error")) break
                silent = if (status.isNotBlank()) 0 else silent + 1
                if (silent >= 150) throw MediaException("$stage: the device stopped reporting on this task")
            }
            if (d.optString("status") != "completed") {
                val why = listOf("error", "message", "status").map { d.opt(it) }.firstOrNull { it != null && it.toString().isNotBlank() && it.toString() != "null" }
                throw MediaException("$stage: ${why ?: "failed"}")
            }
            val out = d.optJSONObject("result")?.optJSONObject("output") ?: JSONObject()
            val payloadKey = listOf("glb", "artifact", "image", "mesh").firstOrNull { out.opt(it) is String } ?: ""
            val arts = out.optJSONArray("artifacts")?.takeIf { it.length() > 0 }?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
                ?: listOf(
                    JSONObject().put("artifact_type", out.optString("artifact_type").ifBlank { "mesh_glb" })
                        .put("filename", out.opt("filename")).put("mime_type", out.opt("mime_type")).put("payload_key", payloadKey)
                )
            for (art in arts) {
                val kind = art.optString("artifact_type").takeIf { it != "null" } ?: ""
                if (kind.endsWith("_preview") && stage != last) continue
                val aid = art.optString("artifact_id").takeIf { it.isNotBlank() && it != "null" }
                if (aid != null && kind.isNotEmpty()) {
                    val ref = JSONObject().put("task_id", tid).put("artifact_id", aid)
                    refs.put(kind, ref)
                    refs.put("${kind}_artifact", ref)
                }
                val local = !useRefs || kind == "mesh_glb" || kind.endsWith("_preview")
                val inline = out.optString(art.optString("payload_key")).takeIf { it.isNotBlank() && it != "null" && art.optString("payload_key").isNotBlank() }
                val data: ByteArray = when {
                    inline != null -> unb64(inline)
                    aid != null && !local -> continue
                    aid != null -> {
                        p.update("${stage.replaceFirstChar { it.uppercase() }}: downloading the result", null)
                        var got: Reply? = null
                        for (i in 0 until 5) {
                            got = try {
                                c.request("GET", "$tq/artifacts/${c.quote(aid)}$q", null, 600)
                            } catch (e: MediaException) {
                                null
                            }
                            if (got != null && got.code in 1..499) break
                            Thread.sleep(3_000)
                        }
                        if (got == null || !got.ok) throw MediaException("$stage: couldn't fetch its $kind: ${got?.error() ?: "no answer"}")
                        got.bytes
                    }
                    else -> continue
                }
                val fname = art.optString("filename").takeIf { it.isNotBlank() && it != "null" } ?: "$kind.bin"
                val mime = art.optString("mime_type").takeIf { it.isNotBlank() && it != "null" } ?: "application/octet-stream"
                val item = Artifact(fname, data, mime)
                when {
                    kind == "mesh_glb" -> {
                        have["mesh"] = item
                        have["mesh_glb"] = item
                    }
                    kind.startsWith("material") -> {
                        have["material"] = item
                        have["material_artifact"] = item
                    }
                    kind.startsWith("image") || mime.startsWith("image/") -> have["image"] = item
                    kind.endsWith("_preview") -> have["preview"] = item
                    kind.isNotEmpty() -> {
                        have[kind] = item
                        have["${kind}_artifact"] = item
                    }
                }
            }
            done += weight(stage)
            job.cancelPath = null
        }
        val mesh = have["mesh"] ?: have["preview"] ?: throw MediaException("The Tiiny returned no 3D model.")
        val id = store.newId()
        val file = store.saveFile(id, "model.glb", mesh.data)
        // The image it came from stands in for it in the Gallery until it's been viewed (then a picture of the model).
        runCatching { store.saveFile(id, "poster.png", image) }
        val details = listOfNotNull(
            "Took ${fmtDuration((System.currentTimeMillis() - started) / 1000)}",
            if (opts.cutoutModel != null) "cut out by ${short(opts.cutoutModel)}" else null,
            "${opts.precision} detail",
            if (opts.faces > 0) "${opts.faces / 1000}k faces" else "full mesh",
            if (opts.textured) "PBR texture" else "no texture",
            opts.seed?.let { "seed $it" },
        ).joinToString(" · ")
        return ResultEntry(id, "mesh", if (opts.textured) "Textured 3D model" else "3D model", listOf(file), details, model, System.currentTimeMillis())
    }
}
