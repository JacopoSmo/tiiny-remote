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

// Tools: 3D models.

internal fun Tools.stageInputs(stage: String) = when (stage) {
    "background", "shape" -> listOf("image")
    "simplify" -> listOf("mesh")
    "texture" -> listOf("image", "mesh")
    else -> listOf("material_artifact", "mesh_glb")
}

internal fun Tools.stageField(input: String) = when (input) {
    "material_artifact" -> "material"
    "mesh_glb" -> "mesh"
    else -> input
}

/** The Tiiny's refusal that names export=true as what the stage lacks (TRELLIS.2, package of 9 Dec 2026). */
internal fun meshWantsExport(error: String) = error.contains("require export=true", ignoreCase = true)

/** A stage input that wants the model itself ("mesh", "mesh_glb"), not the shape's inner data or an image. */
internal fun meshInput(name: String) = name == "mesh" || name == "mesh_glb"

/**
 * What a stage's input [name] gets by reference: its [own] result of that name; else, for an input that wants the
 * model, the newest result that is a model file ([mesh]), and only for an input the stage requires the newest result
 * that is the model in some form ([last]; Hunyuan3D-2.1's simplify asks for a "mesh" the shape stage calls otherwise).
 * 5.8.93: an [optional] model input got [last] too. TRELLIS.2's texture stage lists "mesh_glb" as an optional edited
 * model; it got the shape's (or simplify's) inner data, a folder on the Tiiny, and failed on every run with "Invalid
 * replacement mesh_glb: Is a directory" (22 Dec 2026, with and without simplify).
 */
internal fun meshRefFor(name: String, optional: Boolean, own: JSONObject?, mesh: JSONObject?, last: JSONObject?): JSONObject? =
    own ?: if (!meshInput(name)) null else if (optional) mesh else mesh ?: last

/** A result that carries the model in some form: not a preview, a material, a texture, an image or a projection. */
internal fun modelKind(kind: String) = kind.isNotBlank() && listOf("_preview", "material", "texture", "image", "projection", "condition").none { kind.contains(it) }

/** The free places for a 3D task as the Tiiny's concurrency-status says (0: one is running); null: it doesn't say. */
internal fun meshSlots(o: JSONObject?): Int? {
    val limiters = o?.optJSONObject("concurrency_limiters") ?: o?.optJSONObject("data")?.optJSONObject("concurrency_limiters")
    return limiters?.optJSONObject("runtime")?.takeIf { it.has("available_slots") && !it.isNull("available_slots") }?.optInt("available_slots", -1)?.takeIf { it >= 0 }
}

/** A 3D task the Tiiny answers 404 for, [times] in a row: it no longer has it (three, as one 404 can be a hiccup). */
internal fun taskGone(code: Int, times: Int) = code == 404 && times >= 3

/** A result that is a model, whatever the Tiiny calls it ("mesh_glb", "shape_mesh", "glb"); never a preview image. */
internal fun meshKind(kind: String) = !kind.endsWith("_preview") && (kind.contains("mesh") || kind.contains("glb"))

internal fun Tools.weight(stage: String) = when (stage) {
    "shape" -> 45.0
    "texture" -> 42.0
    "simplify" -> 3.0
    else -> 5.0
}

fun Tools.meshCaps(c: DeviceClient, model: String): MeshCaps {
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

/** Tiiny Studio's time estimate for a 3D model, in seconds (measured on TiinyOS service 0.1.38). */
fun Tools.meshEstimate(caps: MeshCaps, precision: String, quality: String, faces: Int, textured: Boolean, cutoutSecs: Int): Double {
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

/**
 * The picture a 3D model gets (Tiiny Studio's prep_for_3d). The models take every pixel that isn't fully
 * transparent as part of the subject, and a cut-out leaves faint noise over the background: a flat card or a big
 * floor came out. So nearly see-through pixels (alpha < 32) become fully transparent white, and a picture with
 * see-through parts has its subject cropped and centred on a square it fills to about 95%. Opaque pictures (and
 * anything that isn't a PNG) stay as they are.
 */
internal fun Tools.prepFor3d(png: ByteArray): ByteArray {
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
fun Tools.mesh(
    c: DeviceClient, store: ResultStore, model: String, image: ByteArray, imageMime: String,
    opts: MeshOptions, job: RemoteJob, p: Progress,
): ResultEntry {
    // What went out when the 3D model came back in after the cut-out (5.8.83): put back at the end, like any job's
    // models. Its list was dropped, so those models stayed unloaded.
    val out = ArrayList<String>()
    try {
        return meshMake(c, store, model, image, imageMime, opts, job, p, out)
    } finally {
        store.clearTemps() // a download that never became a result (5.8.115)
        if (out.isNotEmpty()) putBack(c.apart(), model, out, Progress(p.update) { false })
    }
}

private fun Tools.meshMake(
    c: DeviceClient, store: ResultStore, model: String, image: ByteArray, imageMime: String,
    opts: MeshOptions, job: RemoteJob, p: Progress, out: MutableList<String>,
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
        out += makeRoom(c, model, p) // the 3D model may have made way for the image model
    }
    // A picture that's already transparent gets the same clean-up and centring as a cut-out.
    if (opts.cutoutModel == null && sourceMime == "image/png") source = prepFor3d(source)
    val q = "?model=${c.quote(model)}"
    val caps = c.request("GET", "/v1/3d/capabilities$q", null, 30).json().let { it.optJSONObject("data") ?: JSONObject() }
    // Is the model free? Asked once, before the first upload (5.8.92; TiinyOS service 0.1.61 has the request, earlier
    // ones answer 404 and the upload goes ahead as before). Not between this job's own stages.
    if (meshSlots(runCatching { c.request("GET", "/v1/3d/concurrency-status$q", null, 15, log = false, quiet = true).takeIf { it.ok }?.json() }.getOrNull()) == 0)
        throw MediaException("The Tiiny is running another 3D task, and it does one at a time. Try again when that one has finished.")
    val plan = mutableListOf("shape")
    if (opts.faces > 0) plan += "simplify"
    if (opts.textured) plan += listOf("texture", "export")
    caps.optJSONArray("stages")?.let { st ->
        val offered = (0 until st.length()).map { st.optString(it) }.toSet()
        if (offered.isNotEmpty()) plan.retainAll { it in offered }
    }
    if (plan.isEmpty()) throw MediaException("This 3D model offers no shape stage.")
    // What was really done names the result (5.8.112): a stage the model doesn't offer was left out above, and the
    // result still read "Textured 3D model · PBR texture".
    val textured = "texture" in plan
    val simplified = "simplify" in plan
    val useRefs = caps.optBoolean("input_refs", false)
    val refs = JSONObject()
    val have = HashMap<String, Artifact>()
    have["image"] = Artifact(if (sourceMime == "image/png") "input.png" else "input.jpg", source, sourceMime)
    val total = plan.sumOf { weight(it) }
    var done = 0.0
    val last = plan.last()

    var exported = false // texture and export were done in one request
    var meshRef: JSONObject? = null // the newest model a stage returned, whatever the Tiiny called it
    // The newest result that is the model in some form (Hunyuan3D-2.1: "shape", then "geometry"): stands in when none
    // is called a mesh. Never a material or an image: 5.8.51 took the newest result of any name, so the export stage
    // got the texture stage's material as its model and failed ("Is a directory").
    var lastRef: JSONObject? = null
    for (stage in plan) {
        check(p)
        if (stage == "export" && exported && have["mesh"] != null) { done += weight(stage); continue }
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
        // What the stage can do without (TRELLIS.2's texture: the shape's geometry, and "mesh_glb", an edited model).
        val optional = caps.optJSONObject("stage_specs")?.optJSONObject(stage)?.optJSONArray("optional_inputs")
            ?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        // One start of this stage. [dropGeometry]: without the shape's geometry; [exportToo]: export=true in its settings.
        fun start(dropGeometry: Boolean, exportToo: Boolean): Reply {
            val files = ArrayList<DeviceClient.Part>()
            val inrefs = JSONObject()
            for (name in names) {
                if (dropGeometry && name.startsWith("geometry")) continue
                val field = stageField(name)
                // A stage that asks for a "mesh" gets the newest model, also when the stage before named it otherwise
                // (5.8.51: Hunyuan3D-2.1's simplify was refused with "Missing stage input 'mesh'").
                val ref = meshRefFor(name, name in optional, refs.optJSONObject(name), meshRef, lastRef)
                val file = have[name] ?: have["mesh"]?.takeIf { meshInput(name) }
                if (useRefs && ref != null) inrefs.put(name, ref)
                else file?.let { a -> if (files.none { it.field == field }) files.add(DeviceClient.Part(field, a.name, a.mime, a.data)) }
            }
            val sent = if (exportToo) JSONObject(params.toString()).put("export", true) else params
            val fields = mutableListOf("stage" to stage, "params" to sent.toString())
            if (inrefs.length() > 0) fields.add("input_refs" to inrefs.toString())
            ApiLog.add("3D $stage: asks for ${names.joinToString(", ")}; sent ${(inrefs.keys().asSequence().map { "$it (by reference)" } + files.map { "${it.field} (as a file)" }).joinToString(", ").ifBlank { "none of them" }}", "Create")
            return c.multipart("/v1/3d/tasks$q", fields, files, 3600)
        }
        // TRELLIS.2 (package of 9 Dec 2026) lists the shape's geometry as optional for its texture stage and refuses
        // the stage when it comes along without export=true: left out from the start (5.8.50 asked twice each time).
        val noGeometry = stage == "texture" && optional.any { it.startsWith("geometry") }
        var r = start(dropGeometry = noGeometry, exportToo = false)
        // TRELLIS.2's package of 9 Dec 2026 refuses the texture stage as it was asked before ("export_options and
        // geometry_artifact require export=true"). Its two readings are tried in turn and the one it takes is logged:
        // the texture without the shape's geometry (export stays its own stage), then texture and export in one.
        if (r.code == 400 && meshWantsExport(r.error())) {
            ApiLog.add("3D $stage: the Tiiny refused it as asked (${r.error().take(300)}); what it lists for this stage: " +
                "inputs ${caps.optJSONObject("inputs")?.opt(stage)}, settings ${caps.optJSONObject("stage_specs")?.optJSONObject(stage)?.toString()?.take(1200)}", "Create")
            r = start(dropGeometry = true, exportToo = false)
            if (r.code < 300) ApiLog.add("3D $stage: taken without the shape's geometry", "Create")
            else {
                ApiLog.add("3D $stage without the shape's geometry: HTTP ${r.code}: ${r.error().take(300)}", "Create")
                r = start(dropGeometry = false, exportToo = true)
                if (r.code < 300) {
                    exported = true
                    ApiLog.add("3D $stage: taken with export=true (texture and export in one)", "Create")
                }
            }
        }
        if (r.code >= 300) throw MediaException("$stage: ${r.error()}")
        val tid = r.json().optJSONObject("data")?.opt("task_id")?.toString()
            ?: throw MediaException("$stage: the Tiiny didn't start the task.")
        val tq = "/v1/3d/tasks/${c.quote(tid)}"
        job.cancelPath = "POST" to "$tq/cancel$q"
        var silent = 0
        var gone = 0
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
            // A task the Tiiny no longer has (404, say after its restart): said after three such answers (5.8.83).
            // It counted as "no status" and was asked for another five minutes.
            gone = if (st.code == 404) gone + 1 else 0
            if (taskGone(st.code, gone)) throw MediaException("$stage: the Tiiny no longer has this task (it may have restarted). Start it again.")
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
        ApiLog.add("3D $stage: returned ${arts.joinToString(", ") { a -> a.optString("artifact_type").ifBlank { "a result without a name" } + if (a.optString("artifact_id").let { it.isBlank() || it == "null" }) " (in the answer itself)" else "" }}", "Create")
        for (art in arts) {
            val kind = art.optString("artifact_type").takeIf { it != "null" } ?: ""
            if (kind.endsWith("_preview") && stage != last) continue
            val aid = art.optString("artifact_id").takeIf { it.isNotBlank() && it != "null" }
            if (aid != null && kind.isNotEmpty()) {
                val ref = JSONObject().put("task_id", tid).put("artifact_id", aid)
                refs.put(kind, ref)
                refs.put("${kind}_artifact", ref)
                if (meshKind(kind)) meshRef = ref
                if (modelKind(kind)) lastRef = ref
            }
            val local = !useRefs || kind == "mesh_glb" || kind.endsWith("_preview")
            val inline = out.optString(art.optString("payload_key")).takeIf { it.isNotBlank() && it != "null" && art.optString("payload_key").isNotBlank() }
            // The last stage's result goes straight into a file (5.8.115): a shape that wasn't simplified is too large
            // for the phone's memory (26 Dec 2026: "Not enough memory on the phone", twice). An earlier stage's stays in
            // memory as before, since the next stage may get it sent along.
            var kept: java.io.File? = null
            val data: ByteArray = when {
                inline != null -> unb64(inline)
                aid != null && !local -> continue
                aid != null -> {
                    p.update("${stage.replaceFirstChar { it.uppercase() }}: downloading the result", null)
                    val toFile = if (stage == last) store.temp() else null
                    var got: Reply? = null
                    for (i in 0 until 5) {
                        got = try {
                            if (toFile != null) c.download("$tq/artifacts/${c.quote(aid)}$q", toFile, 600)
                            else c.request("GET", "$tq/artifacts/${c.quote(aid)}$q", null, 600)
                        } catch (e: MediaException) {
                            null
                        }
                        if (got != null && got.code in 1..499) break
                        Thread.sleep(3_000)
                    }
                    if (got == null || !got.ok) throw MediaException("$stage: couldn't fetch its $kind: ${got?.error() ?: "no answer"}")
                    if (toFile != null) {
                        kept = toFile
                        ApiLog.add("3D $stage: its $kind is ${String.format(java.util.Locale.ROOT, "%.1f MB", toFile.length() / 1048576.0)}, kept as a file", "Create")
                    }
                    got.bytes
                }
                else -> continue
            }
            val fname = art.optString("filename").takeIf { it.isNotBlank() && it != "null" } ?: "$kind.bin"
            val mime = art.optString("mime_type").takeIf { it.isNotBlank() && it != "null" } ?: "application/octet-stream"
            val item = Artifact(fname, data, mime, kept)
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
    val file = mesh.file?.let { store.saveFile(id, "model.glb", it) } ?: store.saveFile(id, "model.glb", mesh.data)
    // The image it came from stands in for it in the Gallery until it's been viewed (then a picture of the model).
    runCatching { store.saveFile(id, "poster.png", image) }
    val details = listOfNotNull(
        "Took ${fmtDuration((System.currentTimeMillis() - started) / 1000)}",
        if (opts.cutoutModel != null) "cut out by ${short(opts.cutoutModel)}" else null,
        "${opts.precision} detail",
        if (simplified) "${opts.faces / 1000}k faces" else if (opts.faces > 0) "full mesh (this model doesn't simplify)" else "full mesh",
        if (textured) "PBR texture" else if (opts.textured) "no texture (this model paints none)" else "no texture",
        opts.seed?.let { "seed $it" },
    ).joinToString(" · ")
    return ResultEntry(id, "mesh", if (textured) "Textured 3D model" else "3D model", listOf(file), details, model, System.currentTimeMillis())
}
