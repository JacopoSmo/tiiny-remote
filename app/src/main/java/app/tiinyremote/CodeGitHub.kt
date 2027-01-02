package app.tiinyremote

import android.util.Base64
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import app.tiinyremote.CodeViewModel.Gh
import app.tiinyremote.CodeViewModel.Compared

// Code and GitHub: copy, push, pull, compare, pull request.

// ---------- GitHub ----------

/** A GitHub token (fine-grained, with Contents: read and write), encrypted with the Android Keystore. */
fun CodeViewModel.githubToken(): String = Crypto.decrypt(prefs.getString("gh_token", null)) ?: ""

fun CodeViewModel.setGithubToken(t: String) {
    prefs.edit().putString("gh_token", if (t.isBlank()) null else Crypto.encrypt(t.trim())).apply()
}

fun CodeViewModel.gitTarget(): GitTarget? = _current.value?.let { p ->
    try {
        val o = JSONObject(CodeSeal.readText(File(meta(p), "github.json")))
        GitTarget(o.optString("owner"), o.optString("repo"), o.optString("branch", "main"),
            o.optJSONArray("known")?.let { k -> (0 until k.length()).map { k.optString(it) }.toSet() } ?: emptySet(),
            o.optString("default").takeIf { it.isNotBlank() },
            o.optJSONObject("base")?.let { b -> b.keys().asSequence().associateWith { b.optString(it) } } ?: emptyMap(),
            o.optString("head").takeIf { it.isNotBlank() },
            o.optJSONArray("skip")?.let { k -> (0 until k.length()).map { k.optString(it) }.toSet() } ?: emptySet())
    } catch (e: Exception) {
        null
    }
}

private fun CodeViewModel.saveTarget(p: String, t: GitTarget) {
    CodeSeal.writeText(
        File(meta(p), "github.json"),
        JSONObject().put("owner", t.owner).put("repo", t.repo).put("branch", t.branch).put("known", JSONArray(t.known.toList()))
            .put("default", t.default ?: "").put("base", JSONObject(t.base as Map<*, *>)).put("head", t.head ?: "").put("skip", JSONArray(t.skip.toList())).toString(),
    )
}

fun CodeViewModel.setGitTarget(owner: String, repo: String, branch: String): Boolean {
    val p = _current.value ?: return false
    // Only names GitHub allows: nothing that would lead the token to another of GitHub's addresses.
    val name = Regex("[A-Za-z0-9_.-]+")
    if (!name.matches(owner.trim()) || !name.matches(repo.trim()) || owner.trim().startsWith(".") || repo.trim().startsWith(".")) {
        _note.value = "Owner and repository: letters, digits, - _ and . only."
        return false
    }
    if (!branchOk(branch.trim())) {
        _note.value = "Branch: letters, digits, - _ . and / only, without \"..\"."
        return false
    }
    val old = gitTarget()
    val same = old != null && old.owner == owner.trim() && old.repo == repo.trim()
    val sameBranch = same && old!!.branch == branch.trim().ifBlank { "main" }
    saveTarget(p, GitTarget(owner.trim(), repo.trim(), branch.trim().ifBlank { "main" }, if (same) old!!.known else emptySet(), if (same) old!!.default else null,
        if (sameBranch) old!!.base else emptyMap(), if (sameBranch) old!!.head else null, if (sameBranch) old!!.skip else emptySet()))
    return true
}

/** A branch (or a file path) in a GitHub API path: each part encoded, the slashes kept ("feature/x", "my file.js"). */
// A part that is "." or ".." (or empty) is left out (5.8.31): kept, it led the request, with its token, to another
// of GitHub's addresses than the one meant.
private fun CodeViewModel.seg(b: String) = b.split('/').filter { it.isNotBlank() && it != "." && it != ".." }
    .joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

/** A branch name GitHub could have: no "..", no part that is only dots, nothing a web address would read as a sign. */
private fun CodeViewModel.branchOk(b: String) = b.isBlank() || (Regex("[A-Za-z0-9_./-]{1,200}").matches(b) && ".." !in b && b.split('/').none { it.isBlank() || it.all { c -> c == '.' } })

/** [quiet404]: a 404 that's expected (a branch not made yet) isn't logged as a problem (5.8.22). */
private fun CodeViewModel.gh(method: String, path: String, body: JSONObject? = null, raw: Boolean = false, quiet404: Boolean = false): Gh {
    val conn = URL("https://api.github.com$path").openConnection() as HttpURLConnection
    // Android's HttpURLConnection (OkHttp inside) takes PATCH; the plain Java one doesn't: then POST with an override header.
    try {
        conn.requestMethod = method
    } catch (e: java.net.ProtocolException) {
        conn.requestMethod = "POST"
        conn.setRequestProperty("X-HTTP-Method-Override", method)
    }
    conn.connectTimeout = 15_000
    conn.readTimeout = 60_000
    conn.setRequestProperty("Accept", if (raw) "application/vnd.github.raw" else "application/vnd.github+json")
    conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
    githubToken().takeIf { it.isNotBlank() }?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
    try {
        if (body != null) {
            val b = body.toString().toByteArray()
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(b) }
        }
        val code = conn.responseCode
        val text = (if (code >= 400) conn.errorStream else conn.inputStream)?.use { String(it.readBytes(), Charsets.UTF_8) } ?: ""
        if (code >= 400 && !(quiet404 && code == 404)) ApiLog.add("GitHub $method $path -> HTTP $code: ${text.take(200)}", "Code")
        return Gh(code, text)
    } finally {
        conn.disconnect()
    }
}

/** A download from GitHub (following its redirect to codeload), up to [max] bytes; null if it fails or is bigger. */
private fun CodeViewModel.ghBytes(path: String, max: Long): ByteArray? {
    val conn = URL("https://api.github.com$path").openConnection() as HttpURLConnection
    conn.setRequestProperty("Accept", "application/vnd.github.raw")
    githubToken().takeIf { it.isNotBlank() }?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
    conn.connectTimeout = 15_000
    conn.readTimeout = 60_000
    return try {
        if (conn.responseCode == 200) conn.inputStream.use { Docs.readAtMost(it, max) } else null
    } finally {
        conn.disconnect()
    }
}

private fun CodeViewModel.why(r: Gh) = try {
    r.json().optString("message").ifBlank { "HTTP ${r.code}" }
} catch (e: Exception) {
    "HTTP ${r.code}"
} + when (r.code) {
    401 -> " (the token is wrong or expired)"
    403, 404 -> " (no access: check the name, and that the token may use this repository)"
    else -> ""
}

private fun CodeViewModel.github(label: String, block: suspend () -> String) {
    if (_busy.value != null) {
        _note.value = "Wait until the answer is finished first."
        return
    }
    _busy.value = label
    viewModelScope.launch {
        try {
            _note.value = withContext(Dispatchers.IO) { block() }.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            _note.value = "GitHub: ${e.message}"
        } catch (e: OutOfMemoryError) {
            _note.value = "GitHub: that's too big for the phone's memory."
        } finally {
            refreshFiles()
            _busy.value = null
        }
    }
}

/** Git's own name for a file's content, to skip files GitHub already has unchanged. */
private fun CodeViewModel.blobSha(b: ByteArray): String {
    val md = MessageDigest.getInstance("SHA-1")
    md.update("blob ${b.size}\u0000".toByteArray())
    return md.digest(b).joinToString("") { "%02x".format(it) }
}

/** Makes a new private repository with the project's name (and a first commit, so the push has a branch to go on). */
fun CodeViewModel.createRepo() = github("Making the repository…") {
    val p = _current.value ?: return@github "No project open."
    if (githubToken().isBlank()) return@github "Enter a GitHub token first."
    val r = gh("POST", "/user/repos", JSONObject().put("name", p).put("private", true).put("auto_init", true)
        .put("description", "Made with Tiiny Remote"))
    if (!r.ok) return@github "Couldn't make the repository: ${why(r)}"
    val o = r.json()
    saveTarget(p, GitTarget(o.optJSONObject("owner")?.optString("login").orEmpty(), o.optString("name"), o.optString("default_branch", "main")))
    "Private repository ${o.optString("full_name")} made. Push to put the files there."
}

fun CodeViewModel.push(message: String) = github("Pushing to GitHub…") {
    val p = _current.value ?: return@github "No project open."
    val t = gitTarget() ?: return@github "Choose the repository first."
    if (githubToken().isBlank()) return@github "Enter a GitHub token first."
    val repo = "/repos/${t.owner}/${t.repo}"
    // The repository's main branch (a pull request goes into it), known after the first push.
    val def = t.default ?: gh("GET", repo).takeIf { it.ok }?.json()?.optString("default_branch")?.takeIf { it.isNotBlank() }
    var ref = gh("GET", "$repo/git/ref/heads/${seg(t.branch)}", quiet404 = true)
    val base = if ((ref.code == 404 || ref.code == 409) && def != null && t.branch != def) gh("GET", "$repo/git/ref/heads/${seg(def)}") else null
    if (base != null && base.ok) {
        // A branch that isn't there yet: made from the main branch, so the push builds on what's there.
        val made = gh("POST", "$repo/git/refs", JSONObject().put("ref", "refs/heads/${t.branch}").put("sha", base.json().optJSONObject("object")?.optString("sha")))
        if (!made.ok) return@github "Couldn't make the branch ${t.branch}: ${why(made)}"
        ApiLog.add("Made the branch ${t.branch} in ${t.owner}/${t.repo} from $def", "Code")
        ref = gh("GET", "$repo/git/ref/heads/${seg(t.branch)}")
    } else if (ref.code == 404 || ref.code == 409) {
        // An empty repository has no branch yet: the first file through the simple API makes one.
        // Never a file that looks secret (5.8.28: the list starts with dot-files, so .env went first).
        val first = _files.value.firstOrNull { !SecretFiles.secretName(it.path) } ?: return@github "The project has no files to push."
        val bytes = CodeSeal.read(File(dir(p), first.path))
        val r = gh("PUT", "$repo/contents/${seg(first.path)}", JSONObject().put("message", message.ifBlank { "First files from Tiiny Remote" })
            .put("content", Base64.encodeToString(bytes, Base64.NO_WRAP)).put("branch", t.branch))
        if (!r.ok) return@github "Couldn't push: ${why(r)}"
        ref = gh("GET", "$repo/git/ref/heads/${seg(t.branch)}")
    }
    if (!ref.ok) return@github "Couldn't push: ${why(ref)}"
    val head = ref.json().optJSONObject("object")?.optString("sha") ?: return@github "Couldn't push: no branch ${t.branch}."
    val baseTree = gh("GET", "$repo/git/commits/$head").takeIf { it.ok }?.json()?.optJSONObject("tree")?.optString("sha")
        ?: return@github "Couldn't push: couldn't read the branch."
    val treeNow = gh("GET", "$repo/git/trees/$baseTree?recursive=1").takeIf { it.ok }?.json()
    // A list GitHub cut short would make files look missing there (5.8.31; Pull already checked this).
    if (treeNow?.optBoolean("truncated", false) == true) return@github "Couldn't push: the repository is too big for GitHub to list in one go."
    val remoteItems = treeNow?.optJSONArray("tree")?.let { a ->
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("type") == "blob" }
    } ?: emptyList()
    val remote = remoteItems.associate { it.optString("path") to it.optString("sha") }
    // A file's mode as GitHub has it (an executable gradlew or .sh stays executable, 5.8.22).
    val modes = remoteItems.associate { it.optString("path") to it.optString("mode", "100644") }
    // GitHub has changes the project doesn't (5.8.22): pushing would undo them there. ⇓ Pull first.
    if (t.head != null && t.head != head && t.base.isNotEmpty()) {
        val theirs = (remote.keys + t.base.keys).count { remote[it] != t.base[it] }
        if (theirs > 0) return@github "GitHub has newer changes on ${t.branch} (${count(theirs, "file")}) that this project doesn't. " +
            "⇓ Pull them first (🐙 GitHub → Pull), then push."
    }
    // A project attached by hand to a repository it never met (no Pull, no push yet): files of the same name there
    // would be replaced without a word. Asked once; a second Push goes through.
    if (t.head == null && t.base.isEmpty()) {
        val mine = localShas(p)
        val over = mine.filter { (path, sha) -> remote[path] != null && remote[path] != sha && path !in t.skip && !SecretFiles.secretName(path) }.keys.sorted()
        val key = "${t.owner}/${t.repo}@${t.branch}"
        if (over.isNotEmpty() && pushOverAsked != key) {
            pushOverAsked = key
            return@github "GitHub already has ${over.size} of these files in another form (${over.take(3).joinToString(", ")}${if (over.size > 3) "…" else ""}). " +
                "Pushing replaces them there. ⇓ Pull first (🐙 GitHub → Pull) to see GitHub's, or push again to replace them."
        }
    }
    pushOverAsked = null
    val entries = JSONArray()
    val held = ArrayList<String>()
    val unread = ArrayList<String>()   // couldn't be opened here: not pushed, said below
    val pushed = HashSet<String>()
    var changed = 0
    for (f in _files.value) {
        // A file GitHub has in a form the app can't take: never overwritten from here (5.8.22).
        if (f.path in t.skip && f.path in remote) continue
        // A file named for secrets (.env, a key) isn't pushed: said below, so it can be added on github.com on purpose.
        if (SecretFiles.secretName(f.path)) { held.add(f.path); continue }
        val bytes = runCatching { CodeSeal.read(File(dir(p), f.path)) }.getOrNull()
        if (bytes == null) { unread.add(f.path); continue }
        if (remote[f.path] == blobSha(bytes)) continue
        pushed.add(f.path)
        val b = gh("POST", "$repo/git/blobs", JSONObject().put("content", Base64.encodeToString(bytes, Base64.NO_WRAP)).put("encoding", "base64"))
        if (!b.ok) return@github "Couldn't push ${f.path}: ${why(b)}"
        entries.put(JSONObject().put("path", f.path).put("mode", modes[f.path]?.takeIf { it == "100755" } ?: "100644").put("type", "blob").put("sha", b.json().optString("sha")))
        changed++
    }
    val here = _files.value.map { it.path }.toSet()
    val gone = t.known.filter { it !in here && it in remote && it !in t.skip }
    for (g in gone) entries.put(JSONObject().put("path", g).put("mode", "100644").put("type", "blob").put("sha", JSONObject.NULL))
    if (entries.length() == 0) {
        saveTarget(p, t.copy(known = here, default = def ?: t.default, base = syncedBase(p, t, remote, pushed), head = head))
        return@github "Nothing to push: GitHub already has these files." + leftNote(held, unread)
    }
    val tree = gh("POST", "$repo/git/trees", JSONObject().put("base_tree", baseTree).put("tree", entries))
    if (!tree.ok) return@github "Couldn't push: ${why(tree)}"
    val commit = gh("POST", "$repo/git/commits", JSONObject().put("message", message.ifBlank { "Update from Tiiny Remote" })
        .put("tree", tree.json().optString("sha")).put("parents", JSONArray().put(head)))
    if (!commit.ok) return@github "Couldn't push: ${why(commit)}"
    val moved = gh("PATCH", "$repo/git/refs/heads/${seg(t.branch)}", JSONObject().put("sha", commit.json().optString("sha")))
    if (!moved.ok) return@github "Couldn't push: ${why(moved)}"
    saveTarget(p, t.copy(known = here, default = def ?: t.default, base = syncedBase(p, t, remote, pushed), head = commit.json().optString("sha")))
    ApiLog.add("Pushed a project to ${t.owner}/${t.repo} (${t.branch}): $changed changed, ${gone.size} deleted", "Code")
    "Pushed to ${t.owner}/${t.repo}: ${count(changed, "file")} changed" + (if (gone.isNotEmpty()) ", ${gone.size} deleted." else ".") +
        leftNote(held, unread)
}

private fun CodeViewModel.leftNote(held: List<String>, unread: List<String>): String =
    (if (held.isNotEmpty()) " Not pushed, as they look secret: ${held.joinToString(", ").take(200)}." else "") +
        (if (unread.isNotEmpty()) " Not pushed, as the app couldn't open them: ${unread.joinToString(", ").take(200)}." else "")

/** The project's files as git names their content (path → id), to compare with GitHub. */
private fun CodeViewModel.localShas(p: String): Map<String, String> {
    // The files of [p] itself (5.8.31). It listed the OPEN project's files and read those names in [p]: for a
    // repository just copied from GitHub (still the project open before), the record of "as it was on GitHub" came
    // out empty or partial, so a later Push could overwrite newer changes on GitHub, the first Pull reported
    // conflicts that weren't, and files deleted here came back.
    if (p == _current.value) refreshFiles()
    // A file that can't be read (sealed with another phone's key, say) is left out: it stopped every Push and Pull (5.8.28).
    return filesOf(p).mapNotNull { f -> runCatching { f.path to blobSha(CodeSeal.read(File(dir(p), f.path))) }.getOrNull() }.toMap()
}

/**
 * What counts as "the same as on GitHub" after a push: the files here that GitHub really has in this form. A file
 * held back (it looks secret) is not on GitHub, so it must not be recorded: recorded, the next Pull after any
 * commit elsewhere took it for "deleted there" and removed it here (5.8.28).
 */
private fun CodeViewModel.syncedBase(p: String, t: GitTarget, remote: Map<String, String>, pushed: Set<String>): Map<String, String> =
    localShas(p).filter { (path, sha) -> !SecretFiles.secretName(path) && (path in pushed || remote[path] == sha) } +
        t.skip.mapNotNull { k -> remote[k]?.let { k to it } }

/**
 * ⇓ Pull from GitHub (5.8.22): what changed on GitHub since the last import, push or pull comes into the project.
 * The project is copied aside first (↶ Undo a round brings it back). A file changed here too isn't
 * overwritten: it's listed, and you choose.
 */
fun CodeViewModel.pull() = github("Pulling from GitHub…") {
    val p = _current.value ?: return@github "No project open."
    val t = gitTarget() ?: return@github "Choose the repository first."
    val repo = "/repos/${t.owner}/${t.repo}"
    val ref = gh("GET", "$repo/git/ref/heads/${seg(t.branch)}", quiet404 = true)
    if (ref.code == 404) return@github "GitHub has no branch ${t.branch} yet: nothing to pull."
    if (!ref.ok) return@github "Couldn't pull: ${why(ref)}"
    val head = ref.json().optJSONObject("object")?.optString("sha") ?: return@github "Couldn't pull: no branch ${t.branch}."
    if (head == t.head) return@github "Nothing to pull: GitHub has nothing new on ${t.branch} since the last sync."
    val treeSha = gh("GET", "$repo/git/commits/$head").takeIf { it.ok }?.json()?.optJSONObject("tree")?.optString("sha")
        ?: return@github "Couldn't pull: couldn't read the branch."
    val treeJson = gh("GET", "$repo/git/trees/$treeSha?recursive=1").takeIf { it.ok }?.json()
        ?: return@github "Couldn't pull: couldn't read the files there."
    // A listing GitHub cut short would make the missing files look deleted there: not pulled then.
    if (treeJson.optBoolean("truncated", false)) return@github "Couldn't pull: the repository is too big for GitHub to list in one go."
    val items = treeJson.optJSONArray("tree")?.let { a ->
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("type") == "blob" }
    } ?: return@github "Couldn't pull: couldn't read the files there."
    val remote = items.associate { it.optString("path") to it.optString("sha") }
    // Too big for the app (it takes text files up to 300 KB): known by the listing, not downloaded to find out.
    val tooBig = items.filter { it.optLong("size", 0) > 300_000 }.map { it.optString("path") }.toSet()
    val mine = localShas(p)
    val take = ArrayList<Pair<String, String?>>() // path → GitHub's id (null: deleted there)
    val clash = ArrayList<PullConflict>()
    val quietSkip = HashMap<String, String>() // left out before and not here: only its record follows GitHub
    for (path in (remote.keys + t.base.keys + mine.keys).toSortedSet()) {
        val r = remote[path]; val b = t.base[path]; val m = mine[path]
        if (m == null && r != null && (path in t.skip || path in tooBig)) { if (r != b) quietSkip[path] = r; continue }
        if (r == b && t.base.isNotEmpty()) continue   // not changed on GitHub
        if (r == m) continue                           // the same on both sides
        if (r == null && b == null) continue           // only here: left alone
        // A file that looks secret is never on GitHub through this app, so "not there" never means "deleted there"
        // (5.8.28: also for projects whose record still lists it from an earlier push).
        if (r == null && SecretFiles.secretName(path)) continue
        val mineChanged = if (t.base.isEmpty()) m != null else m != b
        if (!mineChanged) take.add(path to r) else clash.add(PullConflict(path, r, m == null, r == null))
    }
    if (take.size + clash.size > 400) return@github "Couldn't pull: ${take.size + clash.size} files changed, more than the 400 the app takes at once."
    if (take.isEmpty() && clash.isEmpty()) {
        // Recorded as synced: only what's the same on both sides (a file only here isn't "on GitHub").
        saveTarget(p, t.copy(head = head, base = mine.filterKeys { remote[it] == mine[it] } + quietSkip, skip = t.skip + quietSkip.keys))
        return@github "Nothing to pull: the files are the same as on GitHub."
    }
    roundDir = null
    snapshot(p, PULL_ROUND)
    var got = 0; var gone = 0
    val written = HashSet<String>(); val deleted = HashSet<String>(); val skippedNow = HashSet<String>()
    for ((path, sha) in take) {
        val f = safe(p, path)
        if (f == null || path in tooBig) { skippedNow.add(path); continue }
        if (sha == null) { if (!f.exists() || f.delete()) { gone++; deleted.add(path) }; continue }
        val bytes = blob(repo, sha)
        if (bytes == null) { skippedNow.add(path); continue }
        f.parentFile?.mkdirs()
        CodeSeal.write(f, bytes)
        written.add(path)
        got++
    }
    // The new base: what came in now counts as synced; files in conflict keep their old base until chosen. A file the
    // app couldn't take (large, binary) is marked: Push never sends an older copy of it over GitHub's newer one.
    val newBase = t.base.toMutableMap()
    for ((path, sha) in take) when {
        path in written -> newBase[path] = sha!!
        path in deleted -> newBase.remove(path)
        path in skippedNow && sha != null -> newBase[path] = sha
    }
    if (t.base.isEmpty()) for ((path, sha) in remote) if (clash.none { it.path == path } && path !in newBase && mine[path] == sha) newBase[path] = sha
    newBase.putAll(quietSkip)
    val skipped = skippedNow.size
    saveTarget(p, t.copy(head = if (clash.isEmpty()) head else t.head, base = newBase,
        known = t.known - deleted + written, skip = t.skip - written - deleted + skippedNow + quietSkip.keys))
    pullHead = head
    _conflicts.value = clash
    ApiLog.add("Code: ⇓ pulled ${t.owner}/${t.repo} (${t.branch}): $got changed, $gone deleted, ${clash.size} in conflict" +
        if (skipped > 0) ", $skipped left out (large or binary)" else "", "Code")
    "Pulled from ${t.owner}/${t.repo}: ${count(got, "file")} changed" + (if (gone > 0) ", $gone deleted" else "") +
        (if (skipped > 0) ", $skipped left out (large or binary)" else "") +
        (if (clash.isNotEmpty()) ". ${clash.size} changed both here and on GitHub: choose for each." else ".") +
        if (roundDir != null) " ↶ Undo a round brings back the project as it was." else " (Over 50 MB: no copy was kept to undo it.)"
}

/**
 * Files of a ⇓ Pull conflict decided, one or several at once (5.8.25): [theirs] takes GitHub's, else this project's
 * stay (and go with the next push). A file that can't be fetched stays in conflict; the others are done.
 */
fun CodeViewModel.resolve(cs: List<PullConflict>, theirs: Boolean) = github(
    (if (theirs) "Taking GitHub's " else "Keeping ") + (cs.singleOrNull()?.path ?: "${cs.size} files") + "…",
) {
    val p = _current.value ?: return@github "No project open."
    val t = gitTarget() ?: return@github "Choose the repository first."
    val base = t.base.toMutableMap()
    val done = ArrayList<String>()
    val failed = ArrayList<String>()
    for (c in cs) {
        val f = safe(p, c.path)
        if (f == null) { failed += c.path; continue }
        if (theirs) {
            if (c.remoteSha == null) f.delete() else {
                val bytes = blob("/repos/${t.owner}/${t.repo}", c.remoteSha)
                if (bytes == null) { failed += c.path; continue }
                f.parentFile?.mkdirs()
                CodeSeal.write(f, bytes)
            }
        }
        if (c.remoteSha == null) base.remove(c.path) else base[c.path] = c.remoteSha
        done += c.path
    }
    val left = _conflicts.value.filter { it.path !in done }
    _conflicts.value = left
    saveTarget(p, t.copy(base = base, head = if (left.isEmpty()) pullHead ?: t.head else t.head))
    if (done.isNotEmpty()) ApiLog.add("Code: ⇓ pull conflict in ${count(done.size, "file")}: ${if (theirs) "took GitHub's" else "kept this project's"}", "Code")
    val what = done.singleOrNull() ?: "${done.size} files"
    (if (done.isEmpty()) "" else if (theirs) "$what: GitHub's version now." else "$what: this project's version stays; the next push sends it.") +
        if (failed.isEmpty()) "" else " Couldn't get from GitHub (large or binary): ${failed.joinToString()}."
}
fun CodeViewModel.compareSeen() { _compared.value = null }
fun CodeViewModel.compare(c: PullConflict) = github("Comparing ${c.path}…") {
    val p = _current.value ?: return@github "No project open."
    val t = gitTarget() ?: return@github "Choose the repository first."
    val f = safe(p, c.path) ?: return@github "Not allowed: ${c.path}"
    val mine = if (c.mineGone || !f.exists()) null else String(CodeSeal.read(f))
    val theirs = if (c.remoteSha == null) null else String(blob("/repos/${t.owner}/${t.repo}", c.remoteSha) ?: return@github "Couldn't get ${c.path} from GitHub (large or binary).")
    val lines = lineDiff(mine?.lines() ?: emptyList(), theirs?.lines() ?: emptyList())
    _compared.value = Compared(c.path, lines, when {
        mine == null -> "Deleted here; all of it is GitHub's."
        theirs == null -> "Deleted on GitHub; all of it is this project's."
        lines.none { it.first != ' ' } -> "Both are the same."
        else -> "${count(lines.count { it.first == '-' }, "line")} only here, ${lines.count { it.first == '+' }} only on GitHub."
    })
    ""
}

/** A file's content from GitHub by its id, up to 300 KB of text (as import takes); null otherwise. */
private fun CodeViewModel.blob(repo: String, sha: String): ByteArray? {
    val r = gh("GET", "$repo/git/blobs/$sha")
    if (!r.ok) return null
    val o = r.json()
    if (o.optLong("size") > 300_000) return null
    val bytes = runCatching { Base64.decode(o.optString("content"), Base64.DEFAULT) }.getOrNull() ?: return null
    return bytes.takeIf { b -> b.take(4000).none { it == 0.toByte() } }
}
fun CodeViewModel.urlOpened() { _openUrl.value = null }

/**
 * Asks to bring the project's branch into the repository's main branch (a pull request, opened in the browser,
 * where the changes show and are merged). One already open for the branch is opened instead.
 */
fun CodeViewModel.pullRequest(title: String) = github("Opening a pull request…") {
    val t = gitTarget() ?: return@github "Choose the repository first."
    if (githubToken().isBlank()) return@github "Enter a GitHub token first."
    val repo = "/repos/${t.owner}/${t.repo}"
    val def = t.default ?: gh("GET", repo).takeIf { it.ok }?.json()?.optString("default_branch")?.takeIf { it.isNotBlank() }
        ?: return@github "Couldn't read the repository's main branch."
    if (t.branch == def) return@github "Push to another branch first: a pull request brings a branch into $def."
    val r = gh("POST", "$repo/pulls", JSONObject().put("title", title.ifBlank { "From Tiiny Remote: ${t.branch}" })
        .put("head", t.branch).put("base", def).put("body", "Made with Tiiny Remote."))
    val url = when {
        r.ok -> r.json().optString("html_url").takeIf { it.startsWith("https://github.com/") }
            ?: return@github "GitHub made the pull request but gave no address: see the repository's Pull requests."
        // One is open already (or nothing differs): the open one, if any.
        r.code == 422 -> gh("GET", "$repo/pulls?state=open&head=${java.net.URLEncoder.encode("${t.owner}:${t.branch}", "UTF-8")}")
            .takeIf { it.ok }?.let { org.json.JSONArray(it.text).optJSONObject(0)?.optString("html_url") }?.takeIf { it.startsWith("https://github.com/") }
            ?: return@github "No pull request: ${t.branch} has nothing that $def hasn't, or GitHub refused (${why(r)})."
        else -> return@github "Couldn't open a pull request: ${why(r)}" + if (r.code == 403) " (the token needs Pull requests: read and write)" else ""
    }
    ApiLog.add("Pull request for ${t.owner}/${t.repo}: ${t.branch} into $def: $url", "Code")
    _openUrl.value = url
    "Pull request: ${t.branch} into $def. It opens on github.com, where the changes show and can be merged."
}

/** Copies a repository into a new project (text files up to 300 KB, at most 400; pictures and other binaries are left out). */
fun CodeViewModel.importRepo(spec: String, branch: String) = github("Getting the repository…") {
    // The owner and repository are the first two parts (5.8.31): of a link to a branch or an issue
    // (…/owner/repo/tree/main, …/issues/3) the last two were taken ("tree/main", "issues/3").
    val m = Regex("^(?:https?://)?(?:www\\.)?(?:github\\.com/)?([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+?)(?:\\.git)?(?:/.*)?$").find(spec.trim())
        ?: return@github "Write it as owner/repository (or paste its github.com link)."
    val (owner, name) = m.destructured
    if (owner.startsWith(".") || name.startsWith(".") || !branchOk(branch.trim())) return@github "That isn't a repository's name (or its branch has signs GitHub doesn't allow)."
    val info = gh("GET", "/repos/$owner/$name")
    if (!info.ok) return@github "Couldn't open $owner/$name: ${why(info)}"
    val br = branch.trim().ifBlank { info.json().optString("default_branch", "main") }
    // The branch's commit first, then exactly that commit downloaded: a commit in between isn't taken for synced (5.8.22).
    val headSha = gh("GET", "/repos/$owner/$name/git/ref/heads/${seg(br)}", quiet404 = true)
        .takeIf { it.ok }?.json()?.optJSONObject("object")?.optString("sha")?.takeIf { it.isNotBlank() }
    // The whole repository in one download (a .zip), so even without a token GitHub's hourly limit isn't reached.
    val zip = ghBytes("/repos/$owner/$name/zipball/${headSha ?: seg(br)}", 60L * 1024 * 1024)
        ?: return@github "Couldn't download $owner/$name (too big, over 60 MB, or no access)."
    var p = clean(name)
    var n = 2
    while (dir(p).exists()) p = clean(name) + "-" + n++
    dir(p).mkdirs()
    val got = HashSet<String>()
    val leftOut = HashSet<String>()
    var skipped = 0
    // A copy that breaks off half-way (a damaged download, a full phone) leaves no half project behind (5.8.84),
    // as "Project from a .zip" does.
    try { java.util.zip.ZipInputStream(zip.inputStream()).use { z ->
        var e = z.nextEntry
        while (e != null) {
            // Entries are "<owner>-<repo>-<commit>/path": the first folder goes.
            val path = e.name.substringAfter('/', "")
            if (!e.isDirectory && path.isNotBlank()) {
                val bytes = Docs.readAtMost(z, 300_000)
                val f = safe(p, path)
                if (f == null || bytes == null || got.size >= 400 || bytes.take(4000).any { it == 0.toByte() }) { skipped++; leftOut.add(path) }
                else {
                    f.parentFile?.mkdirs()
                    CodeSeal.write(f, bytes)
                    got.add(path)
                }
            }
            e = z.nextEntry
        }
    } } catch (e: Exception) {
        dir(p).deleteRecursively()
        return@github "Couldn't copy $owner/$name: ${e.message ?: e.javaClass.simpleName}. Nothing was kept."
    }
    // What was copied, as it was: ⇓ Pull later brings what changed on GitHub since (5.8.22). The files left out are
    // marked: Push never touches them, Pull doesn't count them as changes.
    saveTarget(p, GitTarget(owner, name, br, got, base = localShas(p), head = headSha, skip = leftOut))
    withContext(Dispatchers.Main) {
        _projects.value = listProjects()
        switchTo(p)
    }
    "$owner/$name copied into the project $p: ${got.size} files" + if (skipped > 0) " ($skipped large, binary or excess files left out)." else "."
}
