@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.tiinyremote

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.runtime.derivedStateOf
import androidx.compose.material3.SmallFloatingActionButton

// Thinking depth and chat modes (Chat and Code).
/** The thinking-depth slider: Off, Auto, Low, Medium, High, Very high, Max. A model that always thinks (gpt-oss) can't go to Off. */
@Composable
internal fun DepthSlider(stored: String, alwaysThinks: Boolean, model: String? = null, places: List<String> = emptyList(), onChange: (String) -> Unit) {
    val depth = if (alwaysThinks && stored == "off") "low" else stored
    val i = DEPTHS.indexOf(depth).coerceAtLeast(0)
    Column(Modifier.width(340.dp).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Thinking: ${DEPTH_LABELS[depth]}", style = MaterialTheme.typography.titleSmall)
        Slider(
            value = i.toFloat(),
            onValueChange = { v ->
                val d = DEPTHS[v.roundToInt().coerceIn(0, DEPTHS.lastIndex)]
                onChange(if (alwaysThinks && d == "off") "low" else d)
            },
            valueRange = 0f..DEPTHS.lastIndex.toFloat(),
            steps = DEPTHS.size - 2,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (d in DEPTHS) Text(when (d) { "medium" -> "Mid"; "veryhigh" -> "V.high"; "manual" -> "Man."; else -> DEPTH_LABELS.getValue(d) }, style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            when (depth) {
                "off" -> "Answers at once, without thinking first. Fastest."
                "auto" -> "Picks the depth from each question: little for everyday questions, more for maths, code, analysis and plans."
                "low" -> "Thinks briefly. Good for simple questions and chat."
                "medium" -> "Thinks as much as the model usually does."
                "high" -> "Thinks carefully and checks its result. Slower; more room for the answer."
                "veryhigh" -> "Thinks thoroughly, weighs alternatives and checks each step. Slower still."
                "manual" -> "Thinks as the model usually does (like Mid), with the room you type below."
                else -> "Thinks as long as it needs and double-checks every step. Slowest."
            } + (if (depth == "auto" && "build" in places) " Here never less than Mid: work on code isn't small talk." else "") + if (alwaysThinks) " This model always thinks: Off isn't possible, and its own Low, Medium and High are used." else
                " The model is told how deeply to think; it mostly follows.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Its room (thinking and answer together) per depth: learnt from its own answers once there are enough.
        if (model != null && places.isNotEmpty()) {
            val ctx = LocalContext.current
            var tick by remember { mutableStateOf(0) }
            // Manual: the room typed here, per place (k tokens); learning still starts from it.
            if (depth == "manual") for (place in places) {
                var typed by remember(place) { mutableStateOf((ThinkRoom.manual(ctx, place) / 1024).toString()) }
                val k = typed.toIntOrNull()
                val ok = k != null && k in ThinkRoom.MANUAL_MIN_K..ThinkRoom.MANUAL_MAX_K
                OutlinedTextField(
                    value = typed,
                    onValueChange = { v ->
                        typed = v.filter { it.isDigit() }.take(3)
                        typed.toIntOrNull()?.takeIf { it in ThinkRoom.MANUAL_MIN_K..ThinkRoom.MANUAL_MAX_K }?.let {
                            ThinkRoom.setManual(ctx, place, it); tick++
                        }
                    },
                    label = { Text((when (place) { "build" -> "Build"; "ask" -> "Ask, Learn"; else -> "Room" }) + " (k tokens)") },
                    supportingText = { Text(if (ok) "${k!! * 1024} tokens" else "${ThinkRoom.MANUAL_MIN_K} to ${ThinkRoom.MANUAL_MAX_K}") },
                    isError = !ok,
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
            }
            // Read once per model (and after Reset), not at every redraw of the slider.
            val lines = remember(model, tick) { places.map { it to ThinkRoom.line(ctx, it, model) } }
            val recorded = remember(model, tick) { ThinkRoom.anyRecorded(ctx, model) }
            Spacer(Modifier.height(6.dp))
            Text("Room for ${model.substringAfterLast('/')}", style = MaterialTheme.typography.labelLarge)
            for ((place, line) in lines) Text(
                (when (place) { "build" -> "Build: "; "ask" -> "Ask, Learn: "; else -> "" }) + line,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "* learnt from its own answers (after ${ThinkRoom.MIN_ANSWERS} at a depth: what 9 of 10 needed, plus half; " +
                    "never below half the fixed room; an answer cut off asks for twice its room, up to Max); the others are the fixed room. " +
                    "Room is time: at about 15 tokens a second (Qwen3.8-27B thinking), 16k take some 18 minutes, 128k over 2 hours.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (recorded) DangerButton("Reset what it learnt", onClick = { ThinkRoom.reset(ctx, model); tick++ }, twice = true)
        }
    }
}

/** The chat's modes, with what each does. */
@Composable
internal fun ModeChoices(selected: String, onPick: (String) -> Unit) {
    for ((key, label) in CHAT_MODES) {
        DropdownMenuItem(
            text = {
                Column {
                    Text((if (key == selected) "◉ " else "○ ") + label + if (key != "normal") " " + sign(label) else "")
                    Text(
                        when (key) {
                            "socratic" -> "Guides you to the answer with questions and hints instead of giving it. Ask for the answer and you get it."
                            "student" -> "Teaches: step by step, with examples, shows the method on exercises, and ends with a question to check understanding."
                            else -> "Answers directly."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            modifier = Modifier.width(300.dp),
            onClick = { onPick(key) },
        )
    }
}
