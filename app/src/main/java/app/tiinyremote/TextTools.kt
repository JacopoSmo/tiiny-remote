@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.tiinyremote

import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

// Create → Text (read, compare, rank, classify) and reading text from images.
@Composable
internal fun ReadTool(model: ModelInfo?, notReady: String?, st: StudioViewModel, ocr: Boolean) {
    val tool = if (ocr) "ocr" else "describe"
    var images by remember { mutableStateOf<List<PickedImage>>(emptyList()) }
    var question by rememberSaveable { mutableStateOf("") }
    LabelRow("Source image")
    ImagePickerRow(images, 1, st) { images = it }
    if (!ocr) {
        Field(question, { question = it }, "Question (empty = describe it)", lines = 2, mic = st)
        Explain("Uses a chat model that sees images, e.g. one marked Image-Text-to-Text.")
    }
    val why = notReady ?: if (images.isEmpty()) "Choose an image." else null
    RunPanel(tool, if (ocr) "Read text" else "Describe", why == null, why, st) {
        val m = model!!.id
        val img = images.first().dataUri
        val q = question
        st.run(tool) { c, store, p, _ -> if (ocr) Tools.ocr(c, store, m, img, p) else Tools.describe(c, store, m, img, q, p) }
    }
}

/** Splits a box of text into items: one per line, or per paragraph when blank lines separate them. */
internal fun items(text: String): List<String> {
    val t = text.trim()
    val parts = if (Regex("\\n\\s*\\n").containsMatchIn(t)) t.split(Regex("\\n\\s*\\n")) else t.lines()
    return parts.map { it.trim() }.filter { it.isNotEmpty() }
}

@Composable
internal fun EmbedTool(model: ModelInfo?, notReady: String?, st: StudioViewModel) {
    var texts by rememberSaveable { mutableStateOf("") }
    Field(texts, { texts = it }, "Texts to compare: one per line, or separated by blank lines", lines = 6)
    AddTextRow(st) { texts = AddText.item(texts, it) }
    Explain("Shows how close the texts are in meaning. Useful to test an embedding model before using it for search.")
    val list = items(texts)
    val why = notReady ?: if (list.size < 2) "Enter at least two texts." else null
    RunPanel("embed", "Compare", why == null, why, st) {
        val id = model!!.id
        st.run("embed") { c, store, p, _ -> Tools.embeddings(c, store, id, list, p) }
    }
}

@Composable
internal fun RerankTool(model: ModelInfo?, notReady: String?, st: StudioViewModel) {
    var query by rememberSaveable { mutableStateOf("") }
    var docs by rememberSaveable { mutableStateOf("") }
    Field(query, { query = it }, "Question or search", lines = 2)
    Field(docs, { docs = it }, "Documents: one per line, or separated by blank lines", lines = 8)
    AddTextRow(st) { docs = AddText.item(docs, it) }
    val list = items(docs)
    val why = notReady ?: when {
        query.isBlank() -> "Enter the question."
        list.size < 2 -> "Enter at least two documents."
        else -> null
    }
    RunPanel("rerank", "Rank", why == null, why, st) {
        val id = model!!.id
        val q = query.trim()
        st.run("rerank") { c, store, p, _ -> Tools.rerank(c, store, id, q, list, p) }
    }
}

internal class QuestionDraft(type: String = "noul") {
    var type by mutableStateOf(type)
    var instructions by mutableStateOf("")
    var options by mutableStateOf("")
}

/** Classify's questions as plain strings (type, instructions, options, three a question), and back. */
internal val QuestionsSaver = androidx.compose.runtime.saveable.listSaver<androidx.compose.runtime.snapshots.SnapshotStateList<QuestionDraft>, String>(
    save = { l -> l.flatMap { listOf(it.type, it.instructions, it.options) } },
    restore = { s ->
        androidx.compose.runtime.mutableStateListOf<QuestionDraft>().apply {
            addAll(s.chunked(3).filter { it.size == 3 }.map { (t, i, o) -> QuestionDraft(t).also { q -> q.instructions = i; q.options = o } })
            if (isEmpty()) add(QuestionDraft())
        }
    },
)

@Composable
internal fun ClassifyTool(model: ModelInfo?, notReady: String?, st: StudioViewModel) {
    var text by rememberSaveable { mutableStateOf("") }
    // 5.8.155: kept like the text beside them (they were lost on leaving the page or turning the phone).
    val questions = rememberSaveable(saver = QuestionsSaver) { androidx.compose.runtime.mutableStateListOf(QuestionDraft()) }
    Field(text, { text = it }, "Text to classify", lines = 5)
    AddTextRow(st) { text = AddText.after(text, it) }
    Explain("Ask typed questions about the text; the model answers with probabilities instead of writing text.")
    for ((i, q) in questions.withIndex()) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Question ${i + 1}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    if (questions.size > 1) TextButton(onClick = { questions.removeAt(i) }) { BtnLabel("Remove", androidx.compose.material.icons.Icons.Filled.Close, note = "Take this question out") }
                }
                Chips(listOf("choice" to "Pick one", "score" to "Score", "noul" to "Yes / no"), q.type) { q.type = it }
                Field(q.instructions, { q.instructions = it }, "The question", lines = 2,
                    placeholder = when (q.type) {
                        "choice" -> "e.g. What is this message about?"
                        "score" -> "e.g. How urgent is this?"
                        else -> "e.g. Is this about billing?"
                    })
                when (q.type) {
                    "choice" -> Field(q.options, { q.options = it }, "Options, one per line (name: description)", lines = 4,
                        placeholder = "billing: payments, refunds\nshipping: delivery")
                    "score" -> Field(q.options, { q.options = it }, "Levels from low to high, one per line", lines = 4,
                        placeholder = "not urgent\nsomewhat urgent\nvery urgent")
                }
            }
        }
    }
    if (questions.size < 16) OutlinedButton(onClick = { questions.add(QuestionDraft()) }) { BtnLabel("Add a question", symbol = SIGN_ADD, note = "One more question about the text") }
    val qs = questions.map { Tools.Question(it.type, it.instructions.trim(), it.options.lines().map { l -> l.trim() }.filter { l -> l.isNotEmpty() }) }
    val why = notReady ?: when {
        text.isBlank() -> "Enter the text to classify."
        qs.any { it.instructions.isBlank() } -> "Every question needs its wording."
        qs.any { it.type == "choice" && it.options.size < 2 } -> "Pick-one questions need at least two options."
        qs.any { it.type == "score" && it.options.size < 2 } -> "Score questions need at least two levels."
        else -> null
    }
    RunPanel("classify", "Classify", why == null, why, st) {
        val id = model!!.id
        val t = text.trim()
        st.run("classify") { c, store, p, _ -> Tools.classify(c, store, id, t, qs, p) }
    }
}
