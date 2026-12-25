package app.tiinyremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What an update costs, in words. From Tiiny's developer pages (Models & Inference → Update a model; read 20 Dec 2026):
 * the Tiiny checks that the update can go ahead, then removes the installed version and downloads the new one; a
 * loaded model is stopped, which ends its running requests; if the download fails or is cancelled after the removal,
 * the earlier version is gone.
 */
object UpdateWords {
    const val COST = "The Tiiny removes the installed version first, then downloads the new one. Until that is done the model can't be used. " +
        "A loaded model is stopped, and what it is working on ends."

    fun gb(bytes: Long) = "%.1f GB".format(java.util.Locale.ENGLISH, bytes / 1e9)

    /** One model's line: its versions, what the new one needs and what is free, as the Tiiny says them. */
    fun line(c: TiinyApi.UpdateCheck?, why: String?): String = when {
        c == null -> "The Tiiny didn't say whether there is room" + (why?.let { " ($it)" } ?: "") + ". It checks again when the update starts, and leaves the model as it is if it can't go ahead."
        !c.needUpdate -> "The Tiiny has no newer version of it right now."
        else -> listOfNotNull(
            if (c.local.isNotBlank() && c.cloud.isNotBlank()) "Version ${c.local} → ${c.cloud}" else null,
            c.required?.let { "needs ${gb(it)}" },
            c.available?.let { "free on the Tiiny: ${gb(it)}" },
        ).joinToString(" · ").ifBlank { "A newer version is out." }
    }

    /** May this one start? No newer version, or no room by the Tiiny's own check: no. Not known: yes (the Tiiny checks at the start). */
    fun mayStart(c: TiinyApi.UpdateCheck?) = c == null || (c.needUpdate && c.diskOk != false)

    const val NO_ROOM = "Not enough room on the Tiiny for the new version: delete a model you don't use first (Models)."
}

/**
 * Asks once before an update (5.8.77), as a download does: the versions, what the new one needs and what is free (the
 * Tiiny's own check, GET …/update, which changes nothing), and what an update costs. Several ("Update all"): one
 * question for the list; those the Tiiny has no room or no newer version for are left out and said.
 */
@Composable
internal fun UpdateAsk(vm: MainViewModel, models: List<ModelInfo>, onClose: () -> Unit) {
    if (models.isEmpty()) return onClose()
    val settings = vm.state.value.settings
    // null: still asking. Each model: the Tiiny's answer, or why there is none.
    val checks by produceState<List<Pair<TiinyApi.UpdateCheck?, String?>>?>(null, models.map { it.id }) {
        value = withContext(Dispatchers.IO) {
            val api = TiinyApi(settings.tiinyUrl, settings.apiKey)
            models.map { m -> runCatching { api.updateCheck(m.id) }.fold({ it to null }, { null to (it.message ?: it.javaClass.simpleName).take(120) }) }
        }
    }
    val known = checks
    val go = if (known == null) emptyList() else models.filterIndexed { i, _ -> UpdateWords.mayStart(known[i].first) }
    val noRoom = known != null && known.any { it.first?.diskOk == false }
    val need = known?.sumOf { it.first?.takeIf { c -> UpdateWords.mayStart(c) }?.required ?: 0L } ?: 0L
    val free = known?.mapNotNull { it.first?.available }?.minOrNull()
    val why = off(
        (known == null) to "Asking the Tiiny whether there is room…",
        (known != null && go.isEmpty()) to if (noRoom) UpdateWords.NO_ROOM else "Nothing to update: the Tiiny has no newer version right now.",
    )
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        title = { Text(if (models.size == 1) "Update ${models[0].name}?" else "Update ${models.size} models?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                if (known == null) Text("Asking the Tiiny whether there is room…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else for ((i, m) in models.withIndex()) {
                    val (c, err) = known[i]
                    val bad = c?.diskOk == false
                    Text(
                        (if (models.size > 1) "• ${m.name}: " else "") + UpdateWords.line(c, err) + if (bad) " Not enough room: left out." else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (known != null && models.size == 1 && noRoom) Text(UpdateWords.NO_ROOM, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                if (go.size > 1 && need > 0) Text(
                    "Together they need ${UpdateWords.gb(need)}" + (free?.let { "; free on the Tiiny: ${UpdateWords.gb(it)}" } ?: "") + ". " +
                        "The Tiiny checks each one again as it starts, and leaves a model as it is when there is no room for it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (free != null && need > free) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(UpdateWords.COST)
                Explain("Updates count among the 3 downloads at a time; the rest wait their turn. If the download fails after the removal, the model is gone until you download it again from the Store.")
            }
        },
        confirmButton = {
            TextButton(enabled = why == null, modifier = Modifier.whyOff(why), onClick = {
                go.forEach { vm.updateModel(it) }
                onClose()
            }) { BtnLabel(if (go.size > 1) "Update ${go.size}" else "Update", symbol = "⟳", tag = if (go.size > 1) "${go.size}" else null, note = "Start: the Tiiny removes the installed version and downloads the new one") }
        },
        dismissButton = { TextButton(onClick = onClose) { BtnLabel("Cancel", symbol = "✕") } },
    )
}
