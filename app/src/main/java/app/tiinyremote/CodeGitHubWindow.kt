package app.tiinyremote

import androidx.compose.foundation.layout.size
import androidx.compose.ui.input.key.key
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// Code's GitHub window.

/** GitHub: the token, this project's repository (or a new one), Push, and copying a repository into a new project. */
@Composable
internal fun GitHubDialog(cv: CodeViewModel, project: String?, wrap: Boolean, onClose: () -> Unit) {
    val busy by cv.busy.collectAsState()
    val t = remember(project) { cv.gitTarget() }
    // Read once (5.9.4): it is opened with the phone's key, which this window did again at every letter typed.
    var savedToken by remember { mutableStateOf(cv.githubToken()) }
    var token by remember { mutableStateOf(savedToken) }
    var owner by remember(project) { mutableStateOf(t?.owner ?: "") }
    var repo by remember(project) { mutableStateOf(t?.repo ?: project ?: "") }
    var branch by remember(project) { mutableStateOf(t?.branch ?: "main") }
    var message by remember { mutableStateOf("") }
    var from by remember { mutableStateOf("") }
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    // A pull request opens in the browser.
    val toOpen by cv.openUrl.collectAsState()
    LaunchedEffect(toOpen) { toOpen?.let { u -> runCatching { uri.openUri(u) }; cv.urlOpened() } }
    // After "New private repository" (or a copy), the fields show where the project now goes.
    LaunchedEffect(busy) {
        if (busy == null) cv.gitTarget()?.let { g -> owner = g.owner; repo = g.repo; branch = g.branch }
    }
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f),
        title = { ClosableTitle(onClose) { Text("GitHub") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                // As the API key in Settings (5.8.22): 👁 Show (the phone's unlock first with the app lock on), and no
                // screenshots while it's shown.
                SecretField(token, { token = it }, "Token")
                Explain("A fine-grained token with \"Contents: read and write\" (and \"Administration: write\" to make new repositories), " +
                        "only for the repositories you choose. Kept encrypted on this phone. Public repositories can be copied without one.")
                TextButton(onClick = { runCatching { uri.openUri("https://github.com/settings/personal-access-tokens/new") }.onFailure { otherAppFailed(it) } }) { BtnLabel("Make a token", symbol = SIGN_WEB, note = "Opens GitHub's page for a new fine-grained token") }
                if (token.trim() != savedToken) TextButton(onClick = { cv.setGithubToken(token); savedToken = token.trim() }) { BtnLabel("Save the token", symbol = "✓", note = "Keep it encrypted on this phone") }
                HorizontalDivider()
                if (project != null) {
                    Text("This project: $project", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                        OutlinedTextField(value = owner, onValueChange = { owner = it }, singleLine = true, label = { Text("Owner") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = repo, onValueChange = { repo = it }, singleLine = true, label = { Text("Repository") }, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = branch, onValueChange = { branch = it }, singleLine = true, label = { Text("Branch") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = message, onValueChange = { message = it }, singleLine = true, label = { Text("What changed (commit message)") }, modifier = Modifier.fillMaxWidth())
                    // Push greyed out: why, in words.
                    val pushOff = when {
                        token.isBlank() -> "Push needs the GitHub token (the field at the top)."
                        owner.isBlank() || repo.isBlank() -> "Push needs the owner and the repository."
                        busy != null -> "Push waits until Code has finished: $busy"
                        else -> null
                    }
                    pushOff?.let { ErrorLine(it) }
                    // A to Z, wrapping on narrow screens (5.8.22): ＋ New private repository, ⇓ Pull, ⤴ Push.
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                        OutlinedButton(onClick = { cv.setGithubToken(token); cv.createRepo() }, enabled = busy == null && token.isNotBlank(), modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING, token.isBlank() to "Needs the GitHub token (the field at the top)."))) { BtnLabel("New private repository", symbol = SIGN_ADD, note = "Make a private repository on GitHub with this project's name") }
                        // ⇓ Pull (5.8.22): what changed on GitHub since the last import, push or pull.
                        OutlinedButton(
                            onClick = { if (token.isNotBlank()) cv.setGithubToken(token); if (cv.setGitTarget(owner, repo, branch)) cv.pull() },
                            enabled = busy == null && owner.isNotBlank() && repo.isNotBlank(),
                            modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING, (owner.isBlank() || repo.isBlank()) to "Needs the owner and the repository.")),
                        ) { BtnLabel("Pull", symbol = "⇓", note = "Bring in what changed on GitHub; the project is copied aside first") }
                        Button(
                            onClick = { cv.setGithubToken(token); if (cv.setGitTarget(owner, repo, branch)) cv.push(message) },
                            enabled = busy == null && owner.isNotBlank() && repo.isNotBlank() && token.isNotBlank(), modifier = Modifier.whyOff(pushOff),
                        ) { BtnLabel("Push", symbol = "⤴", note = "Send the project's files to GitHub in one commit") }
                    }
                    // ⇓ Pull's conflicts: changed here and on GitHub. Per file: 👁 Compare, Keep mine, Take GitHub's; with
                    // several, mark some (or All) and decide them together (5.8.25).
                    val clashes by cv.conflicts.collectAsState()
                    var marked by remember { mutableStateOf(setOf<String>()) }
                    val chosen = clashes.filter { it.path in marked }
                    if (clashes.size > 1) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.Center) {
                        Text(if (chosen.isEmpty()) "${clashes.size} files in conflict" else "${chosen.size} of ${clashes.size} marked", style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = { marked = if (chosen.size == clashes.size) emptySet() else clashes.map { it.path }.toSet() }) {
                            BtnLabel(if (chosen.size == clashes.size) "None" else "All", symbol = "☑", note = "Mark every file in conflict, or none")
                        }
                        val none = off((busy != null) to WhyOff.WORKING, chosen.isEmpty() to "Mark files first (the boxes), or All.")
                        TextButton(onClick = { cv.resolve(chosen, theirs = false); marked = emptySet() }, enabled = none == null, modifier = Modifier.whyOff(none)) {
                            BtnLabel("Keep mine", symbol = "✓", note = "For the marked files: this project's versions stay; the next push sends them")
                        }
                        TextButton(onClick = { cv.resolve(chosen, theirs = true); marked = emptySet() }, enabled = none == null, modifier = Modifier.whyOff(none)) {
                            BtnLabel("Take GitHub's", symbol = "⇓", note = "For the marked files: GitHub's versions replace this project's (↶ Undo a round brings them back)")
                        }
                    }
                    for (c in clashes) Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (clashes.size > 1) androidx.compose.material3.Checkbox(checked = c.path in marked, onCheckedChange = { marked = if (it) marked + c.path else marked - c.path })
                            ErrorLine("⚠ ${c.path}: changed here and on GitHub" + when {
                                c.theirsGone -> " (deleted there)"
                                c.mineGone -> " (deleted here)"
                                else -> ""
                            }, Modifier.weight(1f),
                            )
                        }
                        // A to Z: Compare, Keep mine, Take GitHub's.
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                            TextButton(onClick = { cv.compare(c) }, enabled = busy == null, modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING))) {
                                BtnLabel("Compare", symbol = "👁", note = "Both versions line by line, before you choose")
                            }
                            TextButton(onClick = { cv.resolve(listOf(c), theirs = false) }, enabled = busy == null, modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING))) {
                                BtnLabel("Keep mine", symbol = "✓", note = "This project's version stays; the next push sends it")
                            }
                            TextButton(onClick = { cv.resolve(listOf(c), theirs = true) }, enabled = busy == null, modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING))) {
                                BtnLabel("Take GitHub's", symbol = "⇓", note = "GitHub's version replaces this project's")
                            }
                        }
                    }
                    val compared by cv.compared.collectAsState()
                    compared?.let { cmp ->
                        ScaledAlertDialog(
                            scrollText = false,
                            onDismissRequest = { cv.compareSeen() },
                            title = { ClosableTitle({ cv.compareSeen() }) { Text("👁 ${cmp.path}") } },
                            text = {
                                Column {
                                    Text(cmp.note + " Red −: only here. Green +: only on GitHub. Line numbers: a − line's is yours, every other GitHub's.", style = MaterialTheme.typography.bodySmall)
                                    // Only what differs, with two lines around it; long files stay readable. With line
                                    // numbers and the look of 👁 Changes since 5.8.160 ([DiffLines]).
                                    DiffLines(remember(cmp) { EditDiff.fold(cmp.lines) }, wrap, CodeColours.langOf(cmp.path))
                                }
                            },
                            confirmButton = {},
                        )
                    }
                    // A branch other than the main one: its changes can be asked into the main branch.
                    val target = remember(project, busy) { cv.gitTarget() } // read again after a push
                    if (target != null && branch.isNotBlank() && branch.trim() == target.branch && target.default != null && branch.trim() != target.default)
                        OutlinedButton(onClick = { cv.setGithubToken(token); cv.pullRequest(message) }, enabled = busy == null && token.isNotBlank(), modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING, token.isBlank() to "Needs the GitHub token (the field at the top)."))) {
                            BtnLabel("Pull request into ${target.default}", symbol = "⇥", tag = target.default, note = "Opens github.com to see this branch's changes and merge them")
                        }
                    // How Pull and Push work: in "?" (5.8.24: a long paragraph here).
                    HorizontalDivider()
                }
                Text("Copy a repository into a new project", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(value = from, onValueChange = { from = it }, singleLine = true, label = { Text("owner/repository or its link") }, modifier = Modifier.fillMaxWidth())
                OutlinedButton(onClick = { if (token.isNotBlank()) cv.setGithubToken(token); cv.importRepo(from, "") }, enabled = busy == null && from.isNotBlank(), modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING, from.isBlank() to "Enter owner/repository or its link first."))) { BtnLabel("Copy it here", symbol = "⇓", note = "Copy the repository's text files into a new project") }
                Explain("Text files up to 300 KB (at most 400); images and other binary files are left out.")
                busy?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            }
        },
        confirmButton = {},
    )
}
