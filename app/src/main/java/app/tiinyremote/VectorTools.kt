package app.tiinyremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.json.JSONObject

// Create → Image → Vectorise (5.8.95): an image redrawn as an editable drawing (SVG) by an SVG model on the Tiiny
// (baidu/Unlimited-SVG; POST /v1/svg/vectorize, TiinyOS service 0.1.62 or later; Tiiny's developer pages, 22 Dec 2026).

/** A model that redraws images as SVG: by its name, as the Tiiny files it under "Image-Text-to-Text" with the chat models. */
internal fun isSvgName(name: String) = Regex("(^|[-_/ .])svg($|[-_/ .])", RegexOption.IGNORE_CASE).containsMatchIn(name)

/**
 * The request for one image. [temperature] null: exact (the model's own way: the same image gives the same drawing);
 * a number: varied, sampled at that temperature (the pages: about 0 to 0.3 keeps diagrams exact, 0.5 to 0.8 avoids
 * repeated strokes in photos). The answer is asked as JSON, so an unfinished drawing is told from a finished one.
 */
internal fun svgBody(model: String, image: String, temperature: Double?): JSONObject =
    JSONObject().put("model", model).put("image", image).put("response_format", "json").apply {
        if (temperature != null) put("use_sampler", true).put("greedy", false).put("temperature", temperature)
    }

/** The drawing out of the Tiiny's answer; null when it holds none (the model ran out of room before the drawing was whole). */
internal fun svgIn(answer: JSONObject): String? =
    answer.optString("svg").trim().takeIf { answer.optBoolean("has_svg", it.isNotEmpty()) && it.contains("<svg", ignoreCase = true) && it.contains("</svg>", ignoreCase = true) }

/** The settings line under the result: how big the drawing is and how it was made. */
internal fun svgLine(svg: String, temperature: Double?): String =
    "${maxOf(1, svg.toByteArray().size / 1024)} KB SVG · " + if (temperature == null) "exact" else "varied " + String.format(java.util.Locale.ROOT, "%.1f", temperature)

/**
 * The drawing as an image for the Gallery ([side] px on its longer side, on white): drawn on the phone. A drawing the
 * phone can't draw (or a fault in the drawing code) gives a plain card saying so; the SVG itself is kept either way.
 */
internal fun svgPreview(svg: String, side: Int = 1024): ByteArray {
    var w = side
    var h = side
    val doc = try { com.caverock.androidsvg.SVG.getFromString(svg) } catch (t: Throwable) { null }
    try {
        val box = doc?.documentViewBox
        val dw = box?.width()?.takeIf { it > 0 } ?: doc?.documentWidth?.takeIf { it > 0 }
        val dh = box?.height()?.takeIf { it > 0 } ?: doc?.documentHeight?.takeIf { it > 0 }
        if (dw != null && dh != null) { if (dw >= dh) h = maxOf(1, Math.round(side * dh / dw)) else w = maxOf(1, Math.round(side * dw / dh)) }
    } catch (t: Throwable) {
        // the square it is
    }
    val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    canvas.drawColor(android.graphics.Color.WHITE)
    val drawn = try {
        if (doc == null) false else {
            doc.setDocumentWidth("100%")
            doc.setDocumentHeight("100%")
            doc.renderToCanvas(canvas, android.graphics.RectF(0f, 0f, w.toFloat(), h.toFloat()))
            true
        }
    } catch (t: Throwable) {
        false
    }
    if (!drawn) {
        canvas.drawColor(android.graphics.Color.WHITE)
        val paint = android.graphics.Paint().apply { color = android.graphics.Color.DKGRAY; textSize = side / 22f; isAntiAlias = true; textAlign = android.graphics.Paint.Align.CENTER }
        canvas.drawText("SVG drawing", w / 2f, h / 2f - paint.textSize, paint)
        canvas.drawText("(no preview on this phone: open or share the SVG)", w / 2f, h / 2f + paint.textSize, paint)
    }
    return java.io.ByteArrayOutputStream().also { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}

/** Redraws [image] (a data address) as an SVG with the SVG model [model]: the drawing is kept beside its image for the Gallery. */
fun Tools.vectorise(c: DeviceClient, store: ResultStore, model: String, image: String, temperature: Double?, p: Progress): ResultEntry {
    p.update("Drawing it as shapes (seconds for a logo, minutes for a detailed image)", null)
    val r = c.request("POST", "/v1/svg/vectorize", svgBody(model, image, temperature), 3600)
    // The model draws one image at a time (the pages: 409 while another is running).
    if (r.code == 409) throw MediaException("The SVG model is busy with another image. Try again when that one has finished.")
    if (!r.ok) throw MediaException(r.error())
    val svg = svgIn(r.json())
        ?: throw MediaException("The drawing wasn't finished: the model ran out of room before it was whole. Try a simpler image, or a smaller part of it.")
    val id = store.newId()
    store.saveFile(id, "vector.svg", svg.toByteArray(Charsets.UTF_8))
    val png = store.saveFile(id, "vector.png", svgPreview(svg))
    return ResultEntry(id, "image", VECTORISED, listOf(png), VECTORISED + "\n" + svgLine(svg, temperature), model, System.currentTimeMillis())
}

/** The title of a vectorised image: the Gallery files it under Vectorise by it. */
internal const val VECTORISED = "Vectorised image"

@Composable
internal fun VectoriseTool(model: ModelInfo?, notReady: String?, st: StudioViewModel) {
    var images by remember { mutableStateOf<List<PickedImage>>(emptyList()) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var way by rememberSaveable { mutableStateOf(st.setting("svg.way", "exact")) }
    LabelRow("Source image")
    ImagePickerRow(images, 1, st) { images = it }
    Explain("Redraws the image as a drawing made of shapes (SVG): sharp at any size, and editable in a drawing program. " +
        "A logo or a diagram takes seconds, a detailed photo can take minutes. One image at a time.")
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { advanced = !advanced }, modifier = Modifier.hint("Exact or varied drawing")) { Text((if (advanced) "▾ " else "▸ ") + "Advanced") }
                Spacer(Modifier.weight(1f))
                Text(SVG_WAYS.firstOrNull { it.first == way }?.second?.lowercase() ?: "exact", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (advanced) {
                LabelRow("Drawing", "how the model decides")
                Chips(SVG_WAYS, way) { way = it; st.setSetting("svg.way", it) }
                Explain("Exact: the same image always gives the same drawing. Varied, low: a little freedom, keeps the lines and text of diagrams, charts and plans in place. " +
                    "Varied, high: more freedom, avoids repeated strokes in photos.")
            }
        }
    }
    val why = notReady ?: if (images.isEmpty()) "Choose an image." else null
    RunPanel("vectorise", "Vectorise", why == null, why, st) {
        val m = model!!.id
        val img = images.first().dataUri
        val t = svgTemperature(way)
        st.run("vectorise") { c, store, p, _ -> Tools.vectorise(c, store, m, img, t, p) }
    }
}

/** The ways to draw, in order of freedom. */
internal val SVG_WAYS = listOf("exact" to "Exact", "low" to "Varied, low", "high" to "Varied, high")

/** The temperature a way stands for: none for exact, 0.2 for diagrams, 0.7 for photos (within the pages' ranges). */
internal fun svgTemperature(way: String): Double? = when (way) { "low" -> 0.2; "high" -> 0.7; else -> null }
