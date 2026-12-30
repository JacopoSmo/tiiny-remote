package app.tiinyremote
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import app.tiinyremote.Tools.LoopWatch
import app.tiinyremote.Tools.VoiceCaps
import app.tiinyremote.Tools.SongInfo
import app.tiinyremote.Tools.SongOut
import app.tiinyremote.Tools.Question
import app.tiinyremote.Tools.VideoInfo
import app.tiinyremote.Tools.Artifact
import app.tiinyremote.Tools.MeshCaps
import app.tiinyremote.Tools.MeshOptions

// Tools: images (make, edit, describe, read text).

/**
 * Why the Tiiny's detailed image route refused the last image (5.8.46). The plain route only says "Request failed";
 * this one names the cause ("upload TCIM tensor failed…" on a full NPU), which the app showed nowhere.
 */
@Volatile
private var imageWhy: String? = null

/**
 * One image through the streaming route, with a preview every `every` steps (TiinyPaint's way: each preview is
 * a decode of the image so far, ~2.5 s per megapixel, so it makes the image slower). Returns the image as
 * base64, or null when that route can't make it (then the normal one is used).
 */
internal fun Tools.imageStreamed(c: DeviceClient, body: JSONObject, steps0: Int?, every: Int, p: Progress, again: Boolean = true): String? {
    val steps = steps0 ?: modelSteps[body.optString("model")] ?: Learnt.steps(body.optString("model")) ?: ImageFacts.steps(body.optString("model"))
    val (w, h) = body.optString("size").split("x").mapNotNull { it.trim().toIntOrNull() }.let { if (it.size == 2) it[0] to it[1] else return null }
    val s = JSONObject(body.toString()).put("width", w).put("height", h).put("app_id", Work.IMAGE_APP_ID)
    s.remove("size"); s.remove("n"); s.remove("response_format")
    // Which steps to show: every `every` up to the step count. The model's own isn't known until its first refusal
    // names it; until then up to 30 (a model with fewer steps refuses, and the retry uses its count).
    val last = steps ?: 30
    val shown = (every until last step every).toList()
    if (shown.isEmpty()) return null // too few steps for previews
    s.put("stream_return_steps", JSONArray(shown))
    var image: String? = null
    var failed: String? = null
    var final = false // the Tiiny marked the error as the end of it ("terminal": true)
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
                if (steps0 == null && total != null) { modelSteps[body.optString("model")] = total; Learnt.setSteps(body.optString("model"), total) }
                o.optString("image").ifBlank { o.optString("preview") }.let { it.substringAfter("base64,", it) }.takeIf { it.length > 100 }
                    ?.let { try { livePreview.value = unb64(it) to step } catch (e: Exception) { } }
                p.update("Step $step" + (total?.let { " of $it" } ?: ""), total?.let { step * 100 / it })
            }
            event == "completed" -> image = o.optString("image").let { it.substringAfter("base64,", it) }.takeIf { it.length > 100 }
            event == "error" || o.optString("status") == "error" -> {
                ApiLog.add("image/generate/stream error: ${data.take(300)}", "Create")
                final = o.optBoolean("terminal", false)
                failed = o.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                    ?: o.optString("error").takeIf { it.isNotBlank() && !it.startsWith("{") }
                    ?: o.optString("message").ifBlank { o.optString("detail").ifBlank { "unknown" } }
                failed = failed?.let { queueSaid(it, 200, null) } // a full queue comes this way, on HTTP 200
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
        if (!Regex("steps \\((\\d+)\\)").containsMatchIn(f)) imageWhy = f
        // Without a step count the previews were guessed; the answer names the model's own: once more with it.
        Regex("steps \\((\\d+)\\)").find(f)?.groupValues?.get(1)?.toIntOrNull()?.let { n ->
            if (steps0 == null && again && modelSteps[body.optString("model")] != n) {
                modelSteps[body.optString("model")] = n
                Learnt.setSteps(body.optString("model"), n)
                return imageStreamed(c, body, null, every, p, again = false)
            }
        }
        // The Tiiny called it final (5.8.55): said at once with its reason. Before, the plain route was asked as well,
        // which took 6 minutes to fail for the same reason, twice on 17 Dec. A freshly loaded model's "backend fail"
        // still goes to the plain route, which waits for the model to warm up.
        if (final && !f.contains("backend fail", ignoreCase = true)) throw MediaException(imageFailSaid(f))
        return null
    }
    return image
}

/**
 * The Tiiny's reason for a failed image, with what to do where the reason is known to come from a full NPU:
 * "upload TCIM tensor failed" (Tiiny support, 16 Dec 2026) and "load hmm model failed" (17 Dec: Qwen-Image beside
 * flux-3-image-klein at 97% registered, about 111% really; fine once klein was unloaded).
 */
internal fun imageFailSaid(reason: String): String =
    if (listOf("upload TCIM tensor failed", "load hmm model failed").any { reason.contains(it, ignoreCase = true) })
        "$reason. The NPU's memory was probably too full for this image: unload a model, or ■ Unload all and load the models again, then try once more."
    else reason

/** "2 of 4 made" when fewer images came out than were asked for; null when all did. */
internal fun madeOf(made: Int, asked: Int): String? = if (made < asked) "$made of $asked made" else null

/** The image request (one image; the seed is added per image), the same on the phone and for the night shift. */
fun Tools.imageBody(model: String, prompt: String, negative: String, size: String, steps: Int?, guidance: Double?, sources: List<String>): JSONObject {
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

/**
 * The model making an image for Create right now (5.8.86), for ■ Stop: the Tiiny goes on making an image whose request
 * was closed, and only unloading its model ends it (Tiiny support, 21 Dec; "interrupt all" ends chat answers only).
 */
internal object ImageNow {
    @Volatile var model: String? = null
}

fun Tools.image(
    c: DeviceClient, store: ResultStore, model: String, prompt: String, negative: String,
    size: String, steps: Int?, seed: Long?, sources: List<String>, p: Progress,
    count: Int = 1, guidance: Double? = null, previewEvery: Int = 0,
): ResultEntry {
    ImageNow.model = model
    try {
        return imageNow(c, store, model, prompt, negative, size, steps, seed, sources, p, count, guidance, previewEvery)
    } finally {
        ImageNow.model = null
    }
}

private fun Tools.imageNow(
    c: DeviceClient, store: ResultStore, model: String, prompt: String, negative: String,
    size: String, steps: Int?, seed: Long?, sources: List<String>, p: Progress,
    count: Int, guidance: Double?, previewEvery: Int,
): ResultEntry {
    val body = imageBody(model, prompt, negative, size, steps, guidance, sources)
    val n = count.coerceIn(1, 4)
    val began = System.currentTimeMillis()
    val verb = if (sources.isEmpty()) "Generating" else "Editing"
    val id = store.newId()
    val files = ArrayList<String>()
    // The device makes one image per request, so several are separate requests with consecutive seeds.
    for (i in 0 until n) {
        seed?.let { body.put("seed", it + i) }
        var got: String? = null
        imageWhy = null
        var asked = false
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
                // The plain route gives no reason: asked once over the detailed one, which names it (or makes the image).
                if (imageWhy == null && !asked && previewEvery == 0 && r.code >= 500) {
                    asked = true
                    got = runCatching { imageStreamed(c, body, steps, 4, p) }
                        .onFailure { if (imageWhy == null && it.message != r.error()) imageWhy = it.message }
                        .getOrNull().also { livePreview.value = null }
                    if (got != null) break
                }
                throw MediaException(r.error() + (imageWhy?.let { " (the Tiiny's reason: ${imageFailSaid(it)})" } ?: ""))
            }
            Thread.sleep(10_000)
        }
        if (got == null) break
        files.add(store.saveFile(id, if (n == 1) "image.png" else "image_${i + 1}.png", unb64(got)))
    }
    // How long it took against the rule of thumb (5.8.89): what the next estimate for this model rests on, and a note
    // when it took clearly longer than its usual. Only a run that made every image counts.
    if (files.size == n && !p.cancelled()) {
        val (w, h) = size.lowercase().split("x").mapNotNull { it.trim().toIntOrNull() }.let { (it.getOrNull(0) ?: 1024) to (it.getOrNull(1) ?: 1024) }
        val est = imageEstimate(model, w, h, steps, n, sources.isNotEmpty())
        Timings.made("image", model, est, (System.currentTimeMillis() - began) / 1000.0)
            ?.let { ApiLog.add(Timings.said("Making an image", model, it) { r -> "${Math.round(r * est)} s" }, "Create", isProblem = true) }
    }
    val mode = if (sources.isEmpty()) "Image" else "Edited image"
    val details = listOfNotNull(
        size.takeIf { it.isNotBlank() }?.replace("x", " × "),
        steps?.let { "$it steps" }, guidance?.let { "cfg $it" }, seed?.let { "seed $it" },
        // Fewer came out than asked (a later one failed): said with the result (5.8.84; nothing said so).
        madeOf(files.size, n),
    ).joinToString(" · ")
    if (files.size < n) ApiLog.add("$mode: ${files.size} of $n made; the next one failed and the rest weren't tried", "Create", isProblem = true)
    return ResultEntry(id, "image", "$mode: ${prompt.take(60)}", files, "$prompt\n$details".trim(), model, System.currentTimeMillis())
}

/** A read the Tiiny ended with HTTP 5xx after at least this many seconds counts as given up on (96 and 97 s measured). */
internal const val OCR_GAVE_UP_S = 90

/**
 * When Unlimited-Ocr gets an image in parts (5.8.86), by its shape. Tiiny support, 21 Dec: it cuts an image into
 * tiles; 318×1023 gave 30 tiles and 3,377 tokens, over its 3,072, answered only as "Request failed"; 318×400 was read
 * in 13 s. Both figures fit tiles of 448 on an image brought to 1,344 wide (3 × 10 and 3 × 4 tiles), so the shape
 * decides, not the size: this is reckoned from those two figures, not said by Tiiny. An image more than
 * [OCR_WHOLE_UP_TO] times as tall as wide is read in parts no taller than [OCR_PART_SHAPE] times their width (the shape
 * that was read); any other image whole, as before.
 */
internal const val OCR_WHOLE_UP_TO = 2.0
internal const val OCR_PART_SHAPE = 1.25

/** Is [model] the reader that needs tall images in parts (Unlimited-Ocr)? */
internal fun readsInParts(model: String) = model.substringAfterLast('/').contains("unlimited-ocr", ignoreCase = true)

/**
 * Where to cut an image [w]×[h] into parts: the rows the parts end at (the last is [h]). One part unless it is more
 * than [OCR_WHOLE_UP_TO] times as tall as wide. Each cut goes to the evenest row ([evenness]: lower is a gap between
 * lines of text) within the last fifth of the part, so a line of text isn't cut through.
 */
internal fun ocrCuts(w: Int, h: Int, evenness: (Int) -> Double = { 0.0 }): List<Int> {
    if (w <= 0 || h <= 0 || h <= w * OCR_WHOLE_UP_TO) return listOf(h)
    val rows = (w * OCR_PART_SHAPE).toInt().coerceAtLeast(16)
    val cuts = ArrayList<Int>()
    var from = 0
    while (h - from > rows) {
        val end = from + rows
        val look = (end - rows / 5).coerceAtLeast(from + 1)
        val cut = (end downTo look).minByOrNull { evenness(it) } ?: end // the lowest of equally even rows
        cuts += cut
        from = cut
    }
    // A last strip shorter than a fifth of a part joins the part before it (5.8.87): a strip of a few rows would be a
    // read of its own, and one failed read fails the whole. The joined part stays under the shape that is read whole.
    if (cuts.isNotEmpty() && h - cuts.last() < rows / 5) cuts[cuts.size - 1] = h else cuts += h
    return cuts
}

/** [image] (a data URI) in parts for [ocrCuts], each a JPEG data URI; the whole one when it fits or can't be read. */
private fun ocrParts(image: String): List<String> {
    val bytes = runCatching { Tools.unb64(image.substringAfter("base64,", image)) }.getOrNull() ?: return listOf(image)
    val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return listOf(image)
    val w = bmp.width
    val h = bmp.height
    if (ocrCuts(w, h).size == 1) return listOf(image)
    // A row's evenness: the spread of its brightness, read at most 200 points across.
    val step = (w / 200).coerceAtLeast(1)
    fun evenness(y: Int): Double {
        var sum = 0.0
        var sq = 0.0
        var n = 0
        var x = 0
        while (x < w) {
            val px = bmp.getPixel(x, y.coerceIn(0, h - 1))
            val v = (((px shr 16) and 255) + ((px shr 8) and 255) + (px and 255)) / 3.0
            sum += v; sq += v * v; n++
            x += step
        }
        val mean = sum / n
        return sq / n - mean * mean
    }
    val parts = ArrayList<String>()
    var from = 0
    for (cut in ocrCuts(w, h, evenness = ::evenness)) {
        val part = android.graphics.Bitmap.createBitmap(bmp, 0, from, w, cut - from)
        val out = java.io.ByteArrayOutputStream()
        part.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, out)
        parts += "data:image/jpeg;base64," + android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
        from = cut
    }
    return parts
}

/** Reads the text in a picture with an OCR model (Image-to-Text). */
fun Tools.ocr(c: DeviceClient, store: ResultStore, model: String, image: String, p: Progress): ResultEntry {
    // Unlimited-Ocr: a big image in parts (5.8.86), read one after the other and joined.
    if (readsInParts(model)) {
        val parts = ocrParts(image)
        if (parts.size > 1) {
            ApiLog.add("${short(model)}: the image is read in ${parts.size} parts (it refuses an image much taller than it is wide)", "Create")
            val texts = parts.mapIndexed { i, part ->
                check(p)
                p.update("Reading part ${i + 1} of ${parts.size}", i * 100 / parts.size)
                ocrOne(c, model, part, p)
            }
            return ResultEntry(store.newId(), "ocr", "Text from image", emptyList(), readable(texts.joinToString("\n"), model).trim(), model, System.currentTimeMillis())
        }
    }
    return ResultEntry(store.newId(), "ocr", "Text from image", emptyList(), readable(ocrOne(c, model, image, p), model).trim(), model, System.currentTimeMillis())
}

/** One read of [image]: its text (not yet made readable). */
private fun Tools.ocrOne(c: DeviceClient, model: String, image: String, p: Progress): String {
    p.update("Reading the text", null)
    // A model known to answer through the chat route is asked there at once (5.8.57), and only there (5.8.58): a
    // timeout or a model that isn't loaded is that route's answer, and asking the other route first would only add
    // its refusal and a second wait. Only "this model doesn't do chat" sends it back to the usual way.
    if (Learnt.ocrByChat(model)) {
        try {
            val began = System.currentTimeMillis()
            // Its time is kept too (5.8.112): a model read this way had no "Reading" figures in Tests → Timings.
            return ocrByChat(c, model, image).also { Timings.note("ocr", model, (System.currentTimeMillis() - began) / 1000.0) }
        } catch (e: MediaException) {
            if (!e.message.orEmpty().contains("does not support", ignoreCase = true)) throw e
            Learnt.setOcrByChat(model, false)
        }
    }
    val asked = System.currentTimeMillis()
    val r = c.request(
        "POST", "/v1/ocr?model=${c.quote(model)}",
        JSONObject().put("input", image).put("response_format", "json"), 300,
    )
    var text: String? = null
    if (r.ok) {
        text = r.json().optJSONArray("data")?.optJSONObject(0)?.optString("text")
    } else if (r.code == 400 && "chat/completions" in r.error()) {
        // TiinyOS 1.1.0: GLM-OCR answers through the chat route (/v1/ocr says so), over USB too.
        // Noted as soon as the Tiiny names the route (5.8.58), not after the answer: on 17 Dec the answer never came,
        // nothing was noted, and the next photo asked /v1/ocr again.
        Learnt.setOcrByChat(model, true)
        text = ocrByChat(c, model, image)
    } else if (r.error().contains("endpoint not found", ignoreCase = true)) {
        // GLM-OCR isn't routed by the gateway: ask its own container (Wi-Fi/LAN only), as Tiiny Studio does.
        text = ocrDirect(c, model, image)
    }
    // A fault of the Tiiny's without a reason (HTTP 5xx, "Request failed"): said with what is known, and with how long
    // the read took (5.8.66). Unlimited-Ocr answered so 10 times on 18 and 19 Dec 2026, at 6% to 93% of the NPU's memory,
    // also alone on an empty NPU: the two reads whose start the log holds ended after 96 and 97 s, the model still
    // busy on the CPU afterwards. It read two short texts (105 and 92 characters) in at most 62 and 43 s, and never
    // the photo the other readers returned 592 to 650 characters for (PP-OCRv6-Medium in 8 s). The sentence about
    // nearly full memory (5.8.65) is gone: those failures were this limit. MiniCPM-OCR-1.0's two HTTP 500 of 17 Dec
    // stand unexplained; their length wasn't logged.
    if (text == null && r.code >= 500) {
        val took = (System.currentTimeMillis() - asked) / 1000
        throw MediaException(r.error() + " (HTTP ${r.code} from /v1/ocr after $took s" + (NpuRoom.measured(Stats.npuMemNow())?.let { "; the Tiiny measured $it used just then" } ?: "") + ")." +
            if (took >= ocrGaveUp(Timings.usual("ocr", model))) " Unlimited-Ocr refuses an image that gives it too many tiles (Tiiny support, 21 Dec); the app sends it a very tall image in parts. A faster reading model (PP-OCRv6-Medium) read the same photo in seconds." else "")
    }
    if (text == null) throw MediaException(r.error())
    // Kept (5.8.89) for what is usual for this model; no slow-run note here: a page takes many times a short line.
    Timings.note("ocr", model, (System.currentTimeMillis() - asked) / 1000.0)
    return text
}

/**
 * From how many seconds on a failed read counts as "given up by the Tiiny" (its wording, not a limit on the read):
 * three times what is usual for the model, at least 30 s; [OCR_GAVE_UP_S] while nothing is measured.
 */
internal fun ocrGaveUp(usual: Double?): Long = usual?.let { maxOf(30L, Math.round(it * 3)) } ?: OCR_GAVE_UP_S.toLong()

/**
 * A reading that is the same few syllables over and over is not a text (5.8.58). On 17 Dec GLM-OCR, after several
 * dropped loads and reloads on a full NPU, answered three photos with about 9,000 characters of "bu bu bu", each
 * after minutes; the app passed that on to be translated. A fresh load on an empty NPU read the same photo in 8 s.
 * True from 60 words on when one word is a third of them or more. In a real text the commonest word ("the", a
 * currency in a price list) stays near a tenth; in the three readings of 17 Dec it was 76 to 95%.
 */
internal fun looksLikeNonsense(text: String): Boolean {
    val words = text.split(Regex("[\\s,;.]+")).filter { it.isNotBlank() }
    if (words.size < 60) return false
    val counts = words.groupingBy { it.lowercase() }.eachCount()
    return counts.values.max() * 3 >= words.size
}

/**
 * The way out of a reading model that returns nonsense, as the user found it by trying on 17 Dec: with the model
 * loaded beside the others (also with room freed, also with only one chat model left) the result stayed nonsense;
 * with everything unloaded, the reading model loaded first and read correctly, and the chat model loaded after it.
 */
internal const val READ_AGAIN_WAY = "■ Unload all, then try again: the reading model is then loaded first, into an empty NPU, and reads before the others come back"

/** [text] as read, or the reason it can't be used: nonsense is said as that, with what helped. */
internal fun readable(text: String, model: String): String {
    if (!looksLikeNonsense(text)) return text
    ApiLog.add("Read text: ${model.substringAfterLast('/')} returned ${text.trim().length} characters of the same few syllables over and over (\"${text.trim().take(60)}…\"): not used", "Create", isProblem = true)
    throw MediaException("${model.substringAfterLast('/')} returned nonsense: the same few syllables over and over, not the text in the image. " +
        "Its copy on the NPU has gone wrong. What has helped, and the only thing that did: $READ_AGAIN_WAY. Unloading other models, or loading this one again beside them, didn't.")
}

/** The line that ends a text read only in part: how many pages were read, and why it stopped. */
internal fun pagesCutNote(read: Int, of: Int, why: String) = "(Only ${if (read == 1) "page 1" else "pages 1 to $read"} of $of ${if (read == 1) "was" else "were"} read: page ${read + 1} failed" + (if (why.isBlank()) "" else ": ${why.take(160)}") + ".)"

/** Reads a PDF's rendered pages one by one into one text, with page markers. */
fun Tools.ocrPages(c: DeviceClient, store: ResultStore, model: String, name: String, pages: List<String>, total: Int, p: Progress): ResultEntry {
    val out = StringBuilder()
    var failed = false
    for ((i, page) in pages.withIndex()) {
        check(p)
        p.update("Reading page ${i + 1} of ${pages.size}", i * 100 / pages.size)
        val e = try {
            ocr(c, store, model, page, Progress({ _, _ -> }, p.cancelled))
        } catch (x: Exception) {
            // A page that fails after others were read (5.8.84): what was read is kept and the result says where it
            // ended. The pages already read were thrown away with it. The first page failing, or a stop, is passed on.
            if (i == 0 || p.cancelled()) throw x
            ApiLog.add("Read text: page ${i + 1} of ${pages.size} of $name failed (${x.message}); the ${i} read so far are kept", "Create", isProblem = true)
            out.append(pagesCutNote(i, pages.size, x.message.orEmpty()))
            failed = true
            break
        }
        if (pages.size > 1) out.append("— Page ${i + 1} —\n")
        out.append(e.text.trim()).append("\n\n")
    }
    if (!failed && total > pages.size) out.append("(Only the first ${pages.size} of $total pages were read.)")
    val id = store.newId()
    return ResultEntry(id, "ocr", "Text from $name (read as images)", emptyList(), out.toString().trim(), model, System.currentTimeMillis())
}

/** OCR as a chat: the picture and GLM-OCR's own instruction ("Text Recognition:"). */
internal fun Tools.ocrByChat(c: DeviceClient, model: String, image: String): String {
    val url = if (image.startsWith("data:")) image else "data:image/png;base64,$image"
    val body = JSONObject().put("model", model).put("max_tokens", 4096).put("temperature", 0.0)
        .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", JSONArray()
            .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", url)))
            .put(JSONObject().put("type", "text").put("text", "Text Recognition:")))))
    val r = c.request("POST", "/v1/chat/completions", body, 300)
    if (!r.ok) throw MediaException(r.error())
    return r.json().optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
}

internal fun Tools.ocrDirect(c: DeviceClient, model: String, image: String): String {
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

internal fun Tools.runningPort(c: DeviceClient, model: String): Int? {
    val run = c.request("GET", "/api/v1/models/running", null, 15).json()
    val list = run.optJSONObject("instances")?.optJSONArray("running") ?: return null
    for (i in 0 until list.length()) {
        val r = list.optJSONObject(i) ?: continue
        if (r.optString("model_id") == model) return r.optInt("port").takeIf { it > 0 }
    }
    return null
}

/** Describes a picture (or answers a question about it) with a chat model that sees images. */
fun Tools.describe(c: DeviceClient, store: ResultStore, model: String, image: String, question: String, p: Progress): ResultEntry {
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
