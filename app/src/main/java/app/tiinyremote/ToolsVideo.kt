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

// Tools: video.

fun Tools.videoInfo(c: DeviceClient, model: String): VideoInfo? {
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

internal fun Tools.explainVideo(e: String) = when {
    e.contains("Weight installation failed") ->
        "The Tiiny couldn't fit the video model next to the other loaded models. Unload the others, then try again. (Tiiny: $e)"
    e.contains("exceeded the gateway time limit") || e.contains("GENERATION_TIMEOUT") ->
        "The Tiiny stopped this video at its 1-hour limit. Try 480p, fewer steps or fewer seconds. (Tiiny: $e)"
    else -> e
}

/** Starts a clip and returns the device's id for it. */
/** The video request, the same on the phone and for the night shift. */
fun Tools.videoBody(model: String, prompt: String, size: String, seconds: Int, steps: Int?, seed: Long?, image: String?): JSONObject {
    val body = JSONObject().put("model", model)
        .put("prompt", prompt.ifBlank { "Bring this picture to life" })
        .put("size", size).put("seconds", seconds.toString())
    steps?.let { body.put("steps", it) } // none: the model's own default
    seed?.let { body.put("seed", it) }
    if (image != null) body.put("image", image)
    return body
}

fun Tools.videoStart(
    c: DeviceClient, model: String, prompt: String, size: String, seconds: Int,
    steps: Int?, seed: Long?, image: String?,
): String {
    val r = c.request("POST", "/v1/videos", videoBody(model, prompt, size, seconds, steps, seed, image), 120)
    if (r.code >= 300) throw MediaException(explainVideo(r.error()))
    return r.json().optString("id").takeIf { it.isNotBlank() } ?: throw MediaException("The Tiiny didn't start the clip.")
}

/** Waits for a clip, downloads it and deletes it from the device. Also used to pick up a clip after a restart. */
fun Tools.videoFinish(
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
