package app.tiinyremote

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Canvas as DrawCanvas
import kotlin.random.Random

/**
 * One-tap edits with the FLUX.2-klein-4B specialists from the Store, each trained for one job and its own prompt
 * (fal's LoRAs): mark what to remove or zoom into in red, extend over green borders, or cut out the background.
 */
/** [note]: what its chip does, said on a long press (5.8.81: all four chips said the same). */
private class QuickEdit(val key: String, val label: String, val idPart: String, val prompt: String, val needs: String, val note: String)

private val QUICK_EDITS = listOf( // alphabetical, as shown
    QuickEdit("extend", "Extend the image", "Outpaint", "Fill the green spaces according to the image", "pad",
        "Makes the image bigger: asks which way and by how much, then paints the new parts to match"),
    QuickEdit("remove", "Remove an object", "Object-Remove", "Remove the highlighted object from the scene", "mark",
        "You paint over an object in red, and the model takes it out"),
    QuickEdit("background", "Remove the background", "Background-Remove", "Remove the background from the image", "",
        "Takes the background away at one tap; the subject stays"),
    QuickEdit("zoom", "Zoom into a part", "Zoom", "Zoom into the red highlighted area", "mark",
        "You paint over a part in red, and the model shows that part larger"),
)

/** The marked or padded picture as a PNG for the Tiiny, at most 1024 px on its long side (multiples of 16). */
private fun forModel(b: Bitmap): Pair<PickedImage, String> {
    val k = minOf(1.0, 1024.0 / maxOf(b.width, b.height))
    val w = maxOf(16, (b.width * k / 16).toInt() * 16)
    val h = maxOf(16, (b.height * k / 16).toInt() * 16)
    val s = Bitmap.createScaledBitmap(b, w, h, true)
    val out = java.io.ByteArrayOutputStream()
    s.compress(Bitmap.CompressFormat.PNG, 100, out)
    return PickedImage(out.toByteArray(), "image/png", s) to "${w}x$h"
}

/** The picture in the middle of a pure green canvas, [extra] wider and/or taller: the green is what gets filled in. */
private fun padded(src: Bitmap, sides: String, extra: Float): Bitmap {
    val addW = if (sides != "tall") (src.width * extra).toInt() else 0
    val addH = if (sides != "wide") (src.height * extra).toInt() else 0
    val out = Bitmap.createBitmap(src.width + addW, src.height + addH, Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    c.drawColor(android.graphics.Color.rgb(0, 255, 0))
    c.drawBitmap(src, addW / 2f, addH / 2f, null)
    return out
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickEdits(st: StudioViewModel, models: List<ModelInfo>, source: PickedImage?) {
    var marking by remember { mutableStateOf<QuickEdit?>(null) }
    var extending by remember { mutableStateOf(false) }
    var missing by remember { mutableStateOf<QuickEdit?>(null) }
    fun modelFor(q: QuickEdit) = models.firstOrNull { it.id.contains("klein", true) && it.id.contains(q.idPart, true) }

    fun start(q: QuickEdit, img: Bitmap) {
        val m = modelFor(q) ?: return
        val (pic, size) = forModel(img)
        val seed = Random.nextLong(0, 1L shl 31)
        st.run("edit") { c, store, p, _ ->
            // The specialist is loaded for this one edit; what had to make room comes back afterwards.
            val unloaded = Tools.makeRoom(c, m.id, p)
            try {
                Tools.image(c, store, m.id, q.prompt, "", size, null, seed, listOf(pic.dataUri), p)
            } finally {
                Tools.putBack(c, m.id, unloaded, p)
            }
        }
    }

    LabelRow("Quick edits", "one tap, a model made for each")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        for (q in QUICK_EDITS) AssistChip(
            enabled = source != null || modelFor(q) == null, modifier = Modifier.whyOff(off((source == null && modelFor(q) != null) to "Pick an image first.")).hint(q.note + if (modelFor(q) == null) ". Its model isn't on the Tiiny yet: the tap offers to download it first" else ""),
            onClick = {
                when {
                    modelFor(q) == null -> missing = q
                    source == null -> Unit
                    q.needs == "mark" -> marking = q
                    q.needs == "pad" -> extending = true
                    else -> start(q, source.preview)
                }
            },
            label = { BtnLabel(q.label + if (modelFor(q) == null) " ⇓" else "") },
        )
    }
    // Not on the Tiiny yet: download it from here (asked once, with the size); once it's there, the same tap edits.
    missing?.let { q ->
        val id = Recs.first("q_${q.key}")?.id ?: "fal/FLUX.2-klein-4B-${q.idPart}"
        DownloadAsk(listOf(id), "${q.label} needs this model, trained for exactly that. Once it's on the Tiiny, the same tap does it.") { missing = null }
    }
    val src = source?.preview
    marking?.let { q ->
        if (src != null) MarkDialog(src, if (q.key == "zoom") "Paint over the part to zoom into" else "Paint over what to remove", onClose = { marking = null }) { marked ->
            marking = null
            start(q, marked)
        }
    }
    if (extending && src != null) ExtendDialog(src.width, src.height, keptAtStart = remember { ExtendSize.parse(st.setting("extend.sizes", "")) },
        onKept = { st.setSetting("extend.sizes", ExtendSize.said(it)) }, onClose = { extending = false }, onExact = { w, h ->
        extending = false
        start(QUICK_EDITS.first { it.key == "extend" }, paddedTo(src, w, h))
    }) { sides, extra ->
        extending = false
        start(QUICK_EDITS.first { it.key == "extend" }, padded(src, sides, extra))
    }
}

/** Paint in red over the picture with a finger; the strokes are drawn into the picture the model gets. */
@Composable
private fun MarkDialog(src: Bitmap, title: String, onClose: () -> Unit, onDone: (Bitmap) -> Unit) {
    val strokes = remember { mutableStateListOf<List<Offset>>() } // in the picture's own pixels
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    val brush = maxOf(src.width, src.height) * 0.045f
    FullScreenDialog(onClose) {
        Column(Modifier.fillMaxSize().padding(Space.page), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Explain("Cover it generously; the red goes to the model with the image.")
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val scale = minOf(constraints.maxWidth.toFloat() / src.width, constraints.maxHeight.toFloat() / src.height)
                val wDp = with(androidx.compose.ui.platform.LocalDensity.current) { (src.width * scale).toDp() }
                val hDp = with(androidx.compose.ui.platform.LocalDensity.current) { (src.height * scale).toDp() }
                Box(Modifier.size(wDp, hDp)) {
                    Image(src.asImageBitmap(), null, Modifier.fillMaxSize())
                    DrawCanvas(
                        // 5.8.157: keyed by the scale (it was Unit): after the image's size on screen changes with the window
                        // open, strokes are mapped with the new scale, not the first one.
                        Modifier.fillMaxSize().pointerInput(scale) {
                            detectDragGestures(
                                onDragStart = { current = listOf(it / scale) },
                                onDrag = { ch, _ -> ch.consume(); current = current + (ch.position / scale) },
                                onDragEnd = { strokes.add(current); current = emptyList() },
                                // 5.8.156: a drag the system cancels is kept like one that ended (it stayed on screen and wasn't sent with Apply).
                                onDragCancel = { if (current.isNotEmpty()) strokes.add(current); current = emptyList() },
                            )
                        },
                    ) {
                        for (s in strokes + listOf(current)) for (i in 1 until s.size) drawLine(
                            Color(0xAAFF0000), s[i - 1] * scale, s[i] * scale, brush * scale, StrokeCap.Round,
                        )
                        for (s in strokes + listOf(current)) if (s.size == 1) drawCircle(Color(0xAAFF0000), brush * scale / 2, s[0] * scale)
                    }
                }
            }
            androidx.compose.foundation.layout.FlowRow(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                Button(enabled = strokes.isNotEmpty(), modifier = Modifier.whyOff(off(strokes.isEmpty() to "Draw over the part to change first.")).hint("Send the image with the marked part to the model"), onClick = {
                    val out = src.copy(Bitmap.Config.ARGB_8888, true)
                    val c = Canvas(out)
                    val paint = Paint().apply {
                        color = android.graphics.Color.RED; strokeWidth = brush; strokeCap = Paint.Cap.ROUND
                        style = Paint.Style.STROKE; isAntiAlias = true
                    }
                    for (s in strokes) {
                        if (s.size == 1) c.drawCircle(s[0].x, s[0].y, brush / 2, Paint(paint).apply { style = Paint.Style.FILL })
                        for (i in 1 until s.size) c.drawLine(s[i - 1].x, s[i - 1].y, s[i].x, s[i].y, paint)
                    }
                    onDone(out)
                }) { BtnLabel("Apply", symbol = "✓") }
                TextButton(onClick = { strokes.clear() }, enabled = strokes.isNotEmpty(), modifier = Modifier.whyOff(off(strokes.isEmpty() to "Nothing drawn yet."))) { BtnLabel("Clear", symbol = "🧹", note = "Wipe what you drew and start again") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onClose) { BtnLabel("Cancel", symbol = "✕") }
            }
        }
    }
}

/**
 * Extend to an exact size (5.8.121, decided 26 Dec 2026): the final width and height in pixels, each up to
 * [ExtendSize.MOST] and in steps of 16 (what the edit model is sent); the image stands in the middle, made smaller
 * only if it doesn't fit, and the rest is painted.
 */
object ExtendSize {
    const val MOST = 1024
    const val STEP = 16

    /** A typed side as it will be made: up to the next step of 16, between 16 and 1,024. */
    fun side(typed: Int): Int = (((typed.coerceIn(1, MOST) + STEP - 1) / STEP) * STEP).coerceIn(STEP, MOST)

    /** How large the image stands on a canvas of [w] × [h]: as it is when it fits, else as large as fits. */
    fun fitted(srcW: Int, srcH: Int, w: Int, h: Int): Pair<Int, Int> {
        val k = minOf(1.0, w.toDouble() / srcW, h.toDouble() / srcH)
        return maxOf(1, Math.round(srcW * k).toInt()) to maxOf(1, Math.round(srcH * k).toInt())
    }

    /**
     * The size to make for a shape of [w] × [h] (a video's frame, say): itself when it is within the limit and in
     * steps of 16; else the largest size of exactly that shape that is; else, for a shape no such size has, the
     * nearest by rounding. 1344 × 768 gives 1008 × 576 (both 7 to 4).
     */
    fun forShape(w: Int, h: Int): Pair<Int, Int> {
        if (w <= 0 || h <= 0) return STEP to STEP
        if (w <= MOST && h <= MOST && w % STEP == 0 && h % STEP == 0) return w to h
        fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
        val g = gcd(w, h)
        val (p, q) = w / g to h / g
        val k = MOST / (STEP * maxOf(p, q))
        if (k >= 1) return STEP * p * k to STEP * q * k
        val scale = MOST.toDouble() / maxOf(w, h)
        return side(Math.round(w * scale).toInt()) to side(Math.round(h * scale).toInt())
    }

    /** The same shape, to within 2%: nothing would be stretched or cut. */
    fun sameShape(aw: Int, ah: Int, bw: Int, bh: Int): Boolean =
        aw > 0 && ah > 0 && bw > 0 && bh > 0 && Math.abs(aw.toDouble() * bh / (ah.toDouble() * bw) - 1.0) < 0.02

    // ---- Sizes you keep (5.8.123): kept as "WxH,WxH", the one kept last first, eight at most.
    const val KEPT_MOST = 8
    /** A video's first frame at 480p, offered beside your own: what MiniMax's clips are made at. */
    val VIDEO = listOf(480 to 832, 832 to 480)

    fun parse(kept: String): List<Pair<Int, Int>> = kept.split(',').mapNotNull { one ->
        one.trim().split('x').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 && it.all { n -> n in STEP..MOST } }?.let { it[0] to it[1] }
    }.distinct().take(KEPT_MOST)

    fun said(sizes: List<Pair<Int, Int>>): String = sizes.joinToString(",") { "${it.first}x${it.second}" }
    fun keep(sizes: List<Pair<Int, Int>>, w: Int, h: Int): List<Pair<Int, Int>> = (listOf(w to h) + sizes).distinct().take(KEPT_MOST)
    fun forget(sizes: List<Pair<Int, Int>>, w: Int, h: Int): List<Pair<Int, Int>> = sizes - (w to h)
    fun label(size: Pair<Int, Int>) = "${size.first} × ${size.second}"

    /** Is there anything to paint? Not when the image fills the canvas (to within a step). */
    fun paints(srcW: Int, srcH: Int, w: Int, h: Int): Boolean = fitted(srcW, srcH, w, h).let { (fw, fh) -> w - fw >= STEP || h - fh >= STEP }
}

/** The picture in the middle of a pure green canvas of exactly [w] × [h], made smaller only if it doesn't fit. */
private fun paddedTo(src: Bitmap, w: Int, h: Int): Bitmap {
    val (fw, fh) = ExtendSize.fitted(src.width, src.height, w, h)
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    c.drawColor(android.graphics.Color.rgb(0, 255, 0))
    val pic = if (fw == src.width && fh == src.height) src else Bitmap.createScaledBitmap(src, fw, fh, true)
    c.drawBitmap(pic, (w - fw) / 2f, (h - fh) / 2f, null)
    return out
}

/** The model trained to extend an image (FLUX.2 klein Outpaint), when it is on the Tiiny. */
internal fun extendModel(models: List<ModelInfo>): ModelInfo? = models.firstOrNull { it.id.contains("klein", true) && it.id.contains("Outpaint", true) }

/**
 * Extends [src] to exactly [w] × [h] as a job of its own (5.8.123, for a video's first frame): the image in the
 * middle, the rest painted, by the same model and words as "Extend the image". The result lands in the Gallery.
 */
internal fun StudioViewModel.extendTo(model: ModelInfo, src: Bitmap, w: Int, h: Int) {
    val (pic, size) = forModel(paddedTo(src, w, h))
    val seed = Random.nextLong(0, 1L shl 31)
    val prompt = QUICK_EDITS.first { it.key == "extend" }.prompt
    run("edit") { c, store, p, _ ->
        val unloaded = Tools.makeRoom(c, model.id, p)
        try {
            Tools.image(c, store, model.id, prompt, "", size, null, seed, listOf(pic.dataUri), p)
        } finally {
            Tools.putBack(c, model.id, unloaded, p)
        }
    }
}

/** Where the extending of a video's first frame stands: at work, done ([file], until the Video page has taken it), or not done ([failed]). */
data class FrameFit(val waiting: Boolean = false, val file: String? = null, val failed: String = "") {
    companion object {
        /** What the Video page says when the job ended without an image. */
        fun failed(stopped: Boolean, error: String?) =
            if (stopped) "Extending was stopped; the first frame is as it was." else "Extending didn't work: ${error ?: "no image came back"}. The first frame is as it was."
    }
}

/**
 * [extendTo] for a video's first frame, with its result kept in [StudioViewModel.frameFit] (5.8.125). 27 Dec 2026: he
 * left the Video page while it worked; back there, the image wasn't taken as the first frame.
 */
internal fun StudioViewModel.extendFrameTo(model: ModelInfo, src: Bitmap, w: Int, h: Int) {
    extendTo(model, src, w, h)
    // Only when the job did start (it doesn't with the Tiiny's disk nearly full or a chat at work): else an older
    // edit's result would be taken for the frame.
    if (job.value?.let { it.running && it.tool == "edit" } != true) { _frameFit.value = FrameFit(); return }
    _frameFit.value = FrameFit(waiting = true)
    viewModelScope.launch {
        val j = job.first { it == null || !it.running }
        val made = j?.result?.takeIf { j.tool == "edit" }?.mainFile
        _frameFit.value = if (made != null) FrameFit(file = made) else FrameFit(failed = FrameFit.failed(j?.stopped == true, j?.error))
    }
}

/** The Video page has taken the extended image as its first frame. */
internal fun StudioViewModel.frameFitTaken() { _frameFit.value = FrameFit() }

/** Which way to extend, and by how much. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExtendDialog(srcW: Int, srcH: Int, keptAtStart: List<Pair<Int, Int>>, onKept: (List<Pair<Int, Int>>) -> Unit, onClose: () -> Unit, onExact: (Int, Int) -> Unit, onDone: (String, Float) -> Unit) {
    // Sizes you keep (5.8.123), and a video's first frame at 480p: a tap fills the two fields.
    var kept by remember { mutableStateOf(keptAtStart) }
    var sides by remember { mutableStateOf("all") }
    var extra by remember { mutableStateOf(0.25f) }
    // An exact size (5.8.121): used when both fields hold a number; the chips above are then left aside.
    var typedW by remember { mutableStateOf("") }
    var typedH by remember { mutableStateOf("") }
    val exact = typedW.toIntOrNull()?.let { w -> typedH.toIntOrNull()?.let { h -> ExtendSize.side(w) to ExtendSize.side(h) } }
    val nothing = exact != null && !ExtendSize.paints(srcW, srcH, exact.first, exact.second)
    ScaledAlertDialog(
        onDismissRequest = onClose,
        title = { Text("Extend the image") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                    for ((k, l) in listOf("all" to "All around", "tall" to "Taller", "wide" to "Wider")) {
                        FilterChip( /* value chip */ selected = sides == k, onClick = { sides = k }, label = { Text(l) })
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                    for (e in listOf(0.25f, 0.5f, 1f)) FilterChip( /* value chip */ selected = extra == e, onClick = { extra = e }, label = { Text("+${(e * 100).toInt()}%") })
                }
                Explain("The new parts are painted to match the image.")
                Text("Or an exact size", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(typedW, { typedW = it.filter(Char::isDigit).take(4) }, label = { Text("Width") }, singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number), modifier = Modifier.width(120.dp))
                    OutlinedTextField(typedH, { typedH = it.filter(Char::isDigit).take(4) }, label = { Text("Height") }, singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number), modifier = Modifier.width(120.dp))
                }
                Explain("In pixels, up to ${"%,d".format(java.util.Locale.UK, ExtendSize.MOST)} a side, in steps of ${ExtendSize.STEP}. Your image stands in the middle, made smaller only if it doesn't fit; the rest is painted.")
                // Your sizes first (the one kept last in front), then the two a 480p video's first frame takes.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                    for (size in kept + ExtendSize.VIDEO.filter { it !in kept }) FilterChip( /* value chip */
                        selected = exact == size, onClick = { typedW = "${size.first}"; typedH = "${size.second}" },
                        label = { Text(ExtendSize.label(size) + if (size in kept) "" else " (video)") },
                    )
                }
                if (exact != null) {
                    if (exact in kept) TextButton(onClick = { kept = ExtendSize.forget(kept, exact.first, exact.second); onKept(kept) }) {
                        BtnLabel("Forget this size", symbol = "⊘", note = "Take ${ExtendSize.label(exact)} off your kept sizes")
                    } else TextButton(onClick = { kept = ExtendSize.keep(kept, exact.first, exact.second); onKept(kept) }) {
                        BtnLabel("Keep this size", symbol = "★", note = "Keep ${ExtendSize.label(exact)} as one of your sizes: a tap fills it in next time (up to ${ExtendSize.KEPT_MOST})")
                    }
                }
                if (exact != null) Text(
                    when {
                        nothing -> "Your image already fills ${exact.first} × ${exact.second}: there is nothing to paint. Type a larger size or another shape."
                        exact.first.toString() != typedW || exact.second.toString() != typedH -> "It will be made at ${exact.first} × ${exact.second} pixels."
                        else -> "It will be made at exactly this size; the chips above are left aside."
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { if (exact != null) onExact(exact.first, exact.second) else onDone(sides, extra) }, enabled = !nothing,
                modifier = Modifier.whyOff(off(nothing to "Your image already fills that size.")).hint("Make the image bigger; the new parts are painted to match")) { BtnLabel("Extend", symbol = "✓") }
        },
        dismissButton = { TextButton(onClick = onClose) { BtnLabel("Cancel", symbol = "✕") } },
    )
}
