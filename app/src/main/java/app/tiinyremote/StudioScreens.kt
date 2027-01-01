@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.tiinyremote

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/**
 * Create: the five kinds on top (3D, Audio, Image, Text, Video), the open kind's choices below, and the chosen tool.
 * It opens on Image → Create; Back goes through what you had open before.
 */
@Composable
fun CreateScreen(s: UiState, vm: MainViewModel, st: StudioViewModel, toolId: String?, setTool: (String?) -> Unit, openGallery: (String) -> Unit) {
    // The open tool lives in AppRoot, so its ← back button and Android's back gesture can go back through it.
    val openTool by st.openTool.collectAsState()
    LaunchedEffect(openTool) {
        openTool?.let {
            setTool(it)
            st.toolOpened()
        }
    }
    val current = toolId?.takeIf { id -> TOOLS.any { it.id == id } } ?: "image"
    // Each tool keeps its prompt and choices while another one is open.
    val tools = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    tools.SaveableStateProvider(current) { ToolScreen(TOOLS.first { it.id == current }, s, vm, st, setTool, openGallery) }
}

@Composable
internal fun ToolScreen(tool: Tool, s: UiState, vm: MainViewModel, st: StudioViewModel, switchTo: (String) -> Unit, openGallery: (String) -> Unit) {
    val scroll = rememberScrollState()
    val job by st.job.collectAsState()
    val mine = job?.takeIf { it.tool == tool.id }
    // When this tool's job finishes while you watch, scroll down to the result (5.8.24: opening the tool later, with an
    // earlier result there, scrolled down too; now it stays at the top).
    var sawRunning by remember { mutableStateOf(false) }
    LaunchedEffect(mine?.running, mine?.result?.id, mine?.error) {
        if (mine?.running == true) sawRunning = true
        else if (mine != null && sawRunning) { sawRunning = false; scroll.animateScrollTo(scroll.maxValue) }
    }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(Space.page),
        verticalArrangement = Arrangement.spacedBy(Space.gap),
    ) {
        if (s.device != DeviceState.ONLINE) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
                Text("The Tiiny isn't online: see the Models page.", Modifier.padding(Space.card))
            }
        }
        CreateHeader(tool.id, switchTo, openGallery)
        // Another tool still working: a tap goes back to it.
        job?.takeIf { it.running && it.tool != tool.id }?.let { j ->
            Card(onClick = { switchTo(j.tool) }, modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Working: ${TOOLS.firstOrNull { it.id == j.tool }?.title ?: j.tool} · ${j.message} · tap to open",
                    Modifier.padding(Space.card),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        PickRecommendedOnOpen(tool.id, tool.fits, s, st, fresh = true, oncePerSet = true)
        val model = ModelPicker(tool.id, tool.fits, s, vm, st)
        val notReady = when {
            model == null -> "No model to use."
            !model.running -> "Load the model first."
            else -> null
        }
        when (tool.id) {
            "image" -> ImageTool(model, notReady, st, s.models, edit = false)
            "edit" -> ImageTool(model, notReady, st, s.models, edit = true)
            "ocr" -> TextTool(model, notReady, st)
            "vectorise" -> VectoriseTool(model, notReady, st)
            "describe" -> ReadTool(model, notReady, st, ocr = false)
            "speech" -> SpeechTool(model, notReady, st, s.models)
            "transcribe" -> TranscribeTool(model, notReady, st)
            "loop" -> LoopTool(model, notReady, st, s.models)
            "song" -> SongTool(model, notReady, st, s.models)
            "video" -> VideoTool(model, notReady, st, s.models)
            "embed" -> EmbedTool(model, notReady, st)
            "rerank" -> RerankTool(model, notReady, st)
            "classify" -> ClassifyTool(model, notReady, st)
            "mesh" -> MeshTool(model, notReady, st, s.models)
        }
    }
}
