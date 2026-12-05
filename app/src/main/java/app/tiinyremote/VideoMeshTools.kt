@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.tiinyremote

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import android.Manifest
import android.content.pm.PackageManager
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

// Create → Video and 3D.
/** Tiiny Studio's estimate, measured on TiinyOS 0.1.38: ~5 min per clip, then ~1 min per second at 480p; more pixels and steps cost more. */
internal fun videoEstimate(size: String, seconds: Int, steps: Int): Double {
    val (w, h) = size.split("x").map { it.toDoubleOrNull() ?: 0.0 }.let { (it.getOrElse(0) { 832.0 }) to (it.getOrElse(1) { 480.0 }) }
    return (314 + 60.4 * seconds * Math.pow(w * h / (832.0 * 480.0), 1.75)) * Math.pow(steps / 4.0, 1.4)
}

internal const val VIDEO_LIMIT = 3600.0 // the Tiiny stops a video render after 1 hour

internal fun sizeLabel(c: String): String {
    val (w, h) = c.split("x").map { it.toIntOrNull() ?: 0 }.let { it.getOrElse(0) { 0 } to it.getOrElse(1) { 0 } }
    return "${if (w > h) "Wide" else "Tall"} ${minOf(w, h)}p"
}

@Composable
internal fun VideoTool(model: ModelInfo?, notReady: String?, st: StudioViewModel) {
    var info by remember { mutableStateOf<Tools.VideoInfo?>(null) }
    LaunchedEffect(model?.id, model?.running) {
        info = if (model?.running == true) withContext(Dispatchers.IO) { runCatching { Tools.videoInfo(st.client(), model.id) }.getOrNull() } else null
    }
    // MiniMax-H3-Turbo's values when the model doesn't say (or isn't loaded yet)
    val canvases = info?.canvases?.takeIf { it.isNotEmpty() } ?: listOf("832x480", "480x832", "1344x768", "768x1344")
    val stepOptions = info?.steps?.takeIf { it.isNotEmpty() } ?: listOf(4, 5, 6, 7, 8)
    val defSteps = info?.defaultSteps ?: 7
    val fps = info?.fps ?: 24
    val audio = info?.audio ?: true

    var prompt by rememberDraft(st, "video")
    var size by remember { mutableStateOf(st.setting("video.size", "832x480")) }
    var seconds by remember { mutableStateOf(st.setting("video.seconds", "2")) }
    var steps by remember { mutableStateOf(st.setting("video.steps", "4")) } // "0" = the model's default
    var seed by rememberSaveable { mutableStateOf("") }
    var advanced by remember { mutableStateOf(false) }
    var longOk by remember { mutableStateOf(false) }
    var images by remember { mutableStateOf<List<PickedImage>>(emptyList()) }

    val sz = if (size in canvases) size else canvases.firstOrNull { it == "832x480" } ?: canvases.first()
    val stp = if (steps == "0" || steps.toIntOrNull()?.let { it in stepOptions } == true) steps else "0"
    val usedSteps = stp.toInt().takeIf { it > 0 } ?: defSteps
    val secs = seconds.toIntOrNull() ?: 2
    val est = videoEstimate(sz, secs, usedSteps)
    val over = est > VIDEO_LIMIT
    LaunchedEffect(over) { if (!over) longOk = false }

    Text("Describe the clip", style = MaterialTheme.typography.labelLarge)
    Field(prompt, { prompt = it }, "", lines = 4, placeholder = "e.g. A paper boat drifts down a rainy gutter, the camera follows it low and slow, raindrops splashing around it")
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
        Text(
            "Video is slow on the Tiiny: about ${Tools.fmtDuration(est.toLong())} for these settings (2 s at 480p with 4 steps took 7 minutes). " +
                "The device does nothing else meanwhile; start small.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(12.dp),
        )
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Start from an image", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        Text("optional", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    ImagePickerRow(images, 1, "First frame") { images = it }
    RecentImages(st) { images = listOf(it) }

    Text("Size", style = MaterialTheme.typography.labelLarge)
    Chips(canvases.map { it to sizeLabel(it) }, sz) { size = it; st.setSetting("video.size", it) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Length", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        Text("$fps fps" + if (audio) " · with sound" else "", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    // MiniMax-H3-Turbo is built for clips up to 7 s; longer ones fail at once
    Chips(listOf(2, 3, 5, 7).map { "$it" to "$it s" }, seconds) { seconds = it; st.setSetting("video.seconds", it) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { advanced = !advanced }) { Text((if (advanced) "▾ " else "▸ ") + "Advanced") }
                Spacer(Modifier.weight(1f))
                Text(
                    "$usedSteps steps" + (if (seed.isNotBlank()) " · seed $seed" else ""),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (advanced) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Steps", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    Text("fewer is faster", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Chips(listOf("0" to "Default ($defSteps)") + stepOptions.map { "$it" to "$it" }, stp) { steps = it; st.setSetting("video.steps", it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Seed", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    Text("blank = new each run", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = seed,
                        onValueChange = { v -> seed = v.filter { it.isDigit() }.take(10) },
                        placeholder = { Text("random") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { seed = Random.nextLong(0, 1L shl 31).toString() }) { BtnLabel("Roll", symbol = "🎲") }
                }
            }
        }
    }

    if (over) {
        // what would finish inside the hour: the smallest size in this shape, the fewest steps, as many seconds as fit
        val tall = sz.split("x").let { (it.getOrNull(1)?.toIntOrNull() ?: 0) > (it.getOrNull(0)?.toIntOrNull() ?: 0) }
        val small = canvases.filter { c -> c.split("x").let { (it.getOrNull(1)?.toIntOrNull() ?: 0) > (it.getOrNull(0)?.toIntOrNull() ?: 0) } == tall }
            .minByOrNull { c -> c.split("x").mapNotNull { it.toIntOrNull() }.fold(1) { a, b -> a * b } } ?: sz
        val few = stepOptions.minOrNull() ?: 4
        var fit = secs
        while (fit > 1 && videoEstimate(small, fit, few) > VIDEO_LIMIT * 0.9) fit--
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
            Text(
                "Estimated at ${Tools.fmtDuration(est.toLong())}, but the Tiiny stops a video after 1 hour, so it would end unfinished. " +
                    "At ${sizeLabel(small).substringAfter(' ')} and $few steps, $fit s should fit." +
                    if (longOk) " Tap again to start it anyway." else "",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(12.dp),
            )
        }
    }

    val asked = if (prompt.isBlank() && images.isEmpty()) "Describe the clip, or give it an image to start from." else null
    val why = notReady ?: asked
    RunPanel(
        "video", "Make video  (~${Tools.fmtDuration(est.toLong())})", why == null, why, st,
        tonightReady = model != null && asked == null,
        tonight = { _ ->
            NightJob("video", "Video: ${prompt.trim().take(50)}", JSONObject().put("model", model!!.id).put("body",
                Tools.videoBody(model.id, prompt.trim(), sz, secs, stp.toInt().takeIf { it > 0 }, seed.toLongOrNull(), images.firstOrNull()?.dataUri)))
        },
    ) {
        if (over && !longOk) {
            longOk = true
            return@RunPanel
        }
        longOk = false
        st.video(model!!.id, prompt.trim(), sz, secs, stp.toInt().takeIf { it > 0 }, seed.toLongOrNull(), images.firstOrNull()?.dataUri)
    }
}

/** An image model that can put a subject on a transparent background (Qwen-Image): loaded ones first, then real alpha. */
internal fun cutoutModel(models: List<ModelInfo>): ModelInfo? {
    val ok = Regex("transparent|alpha channel|RGBA", RegexOption.IGNORE_CASE)
    val alpha = Regex("alpha channel|RGBA", RegexOption.IGNORE_CASE)
    return models.filter { it.canEditImages && ok.containsMatchIn(it.desc) }
        .sortedWith(compareBy({ if (it.running) 0 else 1 }, { if (alpha.containsMatchIn(it.desc)) 0 else 1 }))
        .firstOrNull()
}

/** The cut-out keeps the picture's shape at about 512 px on its long side (what Hunyuan3D uses), in steps of 64. */
internal fun cutoutSize(w: Int, h: Int): String {
    val k = 512.0 / maxOf(w, h)
    fun r64(v: Int) = maxOf(256, Math.round(v * k / 64).toInt() * 64)
    return "${r64(w)}x${r64(h)}"
}

@Composable
internal fun MeshTool(model: ModelInfo?, notReady: String?, st: StudioViewModel, models: List<ModelInfo>) {
    var caps by remember { mutableStateOf<Tools.MeshCaps?>(null) }
    LaunchedEffect(model?.id, model?.running) {
        caps = if (model?.running == true) withContext(Dispatchers.IO) { runCatching { Tools.meshCaps(st.client(), model.id) }.getOrNull() } else null
    }
    val t = caps ?: Tools.MeshCaps(
        "hunyuan3d", false, listOf("background", "shape", "simplify", "texture", "export"),
        listOf(Triple("draft", "Draft", "192"), Triple("standard", "Standard", "288"), Triple("high", "High", "384")),
        listOf("fast", "balance", "quality"), emptyList(),
    )
    var images by remember { mutableStateOf<List<PickedImage>>(emptyList()) }
    var precision by remember { mutableStateOf(st.setting("mesh.precision", "draft")) }
    var quality by remember { mutableStateOf(st.setting("mesh.quality", "balance")) }
    var asset by remember { mutableStateOf(st.setting("mesh.asset", "")) }
    var faces by remember { mutableStateOf(st.setting("mesh.faces", "40000")) }
    var texture by remember { mutableStateOf(st.setting("mesh.texture", "true") == "true") }
    var cutout by remember { mutableStateOf(st.setting("mesh.cutout", "true") == "true") }
    var seed by rememberSaveable { mutableStateOf("") }
    var advanced by remember { mutableStateOf(false) }
    val results by st.results.collectAsState()
    val scope = rememberCoroutineScope()

    val prec = if (t.precisions.any { it.first == precision }) precision else t.precisions.firstOrNull()?.first ?: "draft"
    val qual = if (quality in t.qualities) quality else if ("balance" in t.qualities) "balance" else t.qualities.firstOrNull() ?: "balance"
    val nFaces = if (t.simplify) faces.toIntOrNull() ?: 0 else 0
    val tex = texture && t.texture
    val img = images.firstOrNull()
    val cm = cutoutModel(models)
    val cuts = cutout && cm != null && img?.transparent != true
    val cutSecs = if (cuts) 85 + (if (cm.running) 0 else 2 * (cm.loadTimeSec ?: 30)) else 0
    val est = Tools.meshEstimate(t, prec, qual, nFaces, tex, cutSecs)
    val plan = listOfNotNull(if (cuts) "cutout" else null, "shape", if (nFaces > 0) "simplify" else null) + (if (tex) listOf("texture", "export") else emptyList())

    LabelRow("Source image")
    ImagePickerRow(images, 1, "Choose an image") { images = it }
    Text("One object, plain background works best.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val recent = results.filter { it.kind == "image" && it.mainFile != null }.take(12)
    if (recent.isNotEmpty()) {
        LabelRow("From your images")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (e in recent) {
                val f = st.store.file(e.mainFile!!)
                val thumb = rememberThumbnail(f, 256)
                if (thumb != null) {
                    Card(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { Inputs.fromFile(f) }?.let { images = listOf(it) }
                        }
                    }) {
                        Image(thumb.asImageBitmap(), e.title, Modifier.size(84.dp), contentScale = ContentScale.Crop)
                    }
                }
            }
        }
    }

    SwitchRow(
        checked = cutout && cm != null,
        enabled = cm != null,
        title = "Cut out the subject first",
        detail = when {
            cm == null -> "Needs an image model that makes transparent images (Qwen-Image)."
            img?.transparent == true -> "This image already has a transparent background, so it's used as it is."
            else -> "${cm.name} puts the subject on a transparent background first, so the background doesn't end up in the model · adds ~1.5 min" +
                if (cm.running) "" else ", plus loading it (models are swapped back after)"
        },
    ) { cutout = it; st.setSetting("mesh.cutout", it.toString()) }

    if (t.precisions.isNotEmpty()) {
        val hint = t.precisions.map { it.third }.filter { it.isNotBlank() }.let { h ->
            if (h.isEmpty()) "" else if (t.family == "hunyuan3d") "octree " + h.joinToString(" / ") else h.joinToString(" / ") + " px"
        }
        LabelRow("Geometry detail", hint)
        Chips(t.precisions.map { it.first to it.second }, prec) { precision = it; st.setSetting("mesh.precision", it) }
    }
    if (t.qualities.isNotEmpty()) {
        LabelRow("Sampling quality")
        val names = mapOf("fast" to "Fast", "balance" to "Balanced", "quality" to "Best")
        Chips(t.qualities.map { it to (names[it] ?: it) }, qual) { quality = it; st.setSetting("mesh.quality", it) }
    }
    if (t.known && t.assetQualities.isNotEmpty()) {
        LabelRow("Mesh quality", "simplify and export")
        val names = mapOf("fast" to "Fast", "balance" to "Balanced", "quality" to "Best")
        Chips(listOf("" to "Default") + t.assetQualities.map { it to (names[it] ?: it) }, asset) { asset = it; st.setSetting("mesh.asset", it) }
    }
    if (t.simplify) {
        LabelRow("Polygon budget", "simplify before texturing")
        Chips(listOf("0" to "Full", "100000" to "100k", "40000" to "40k", "10000" to "10k"), faces) { faces = it; st.setSetting("mesh.faces", it) }
    }
    if (t.texture) {
        SwitchRow(
            checked = texture,
            title = "PBR texture",
            detail = "Paint colour, metal and roughness maps · adds ~${if (t.family == "trellis2") "2.5" else "5"} min",
        ) { texture = it; st.setSetting("mesh.texture", it.toString()) }
        if (texture && nFaces == 0) {
            Text("Texturing a full-resolution mesh is slow: a 40k budget is recommended.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { advanced = !advanced }) { Text((if (advanced) "▾ " else "▸ ") + "Advanced") }
                Spacer(Modifier.weight(1f))
                Text(if (seed.isNotBlank()) "seed $seed" else "auto", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (advanced) {
                LabelRow("Seed", "blank = new each run")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = seed,
                        onValueChange = { v -> seed = v.filter { it.isDigit() }.take(10) },
                        placeholder = { Text("random") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { seed = Random.nextLong(0, 1L shl 31).toString() }) { BtnLabel("Roll", symbol = "🎲") }
                }
            }
        }
    }

    Text(plan.joinToString(" → "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val why = notReady ?: if (img == null) "Choose an image." else null
    RunPanel("mesh", "Make 3D model" + if (img != null) "  (~${Tools.fmtDuration(est.toLong())})" else "", why == null, why, st) {
        val id = model!!.id
        val pic = img!!
        val opts = Tools.MeshOptions(
            precision = prec,
            quality = qual,
            assetQuality = asset.takeIf { it.isNotBlank() && t.known && it in t.assetQualities },
            faces = nFaces,
            textured = tex,
            seed = seed.toLongOrNull(),
            cutoutModel = if (cuts) cm?.id else null,
            cutoutSize = cutoutSize(pic.preview.width, pic.preview.height),
        )
        st.run("mesh") { c, store, p, rj -> Tools.mesh(c, store, id, pic.bytes, pic.mime, opts, rj, p) }
    }
}
