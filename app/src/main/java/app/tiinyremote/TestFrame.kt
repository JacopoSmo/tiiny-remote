package app.tiinyremote

import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// What the tests have in common (5.9.7; each had its own copy before): kept results, ticked models, a run on the phone.

/**
 * A test's kept results, newest first: the last [most], under [key], in the form each test has written since it exists.
 * What can't be read isn't lost to the next result kept (5.8.88 for the Quality test, now for all): the text goes aside
 * under "[key].unreadable", it is said in the log as "[what] statistics", and the results that can be read stay.
 */
internal class KeptList<T : Any>(
    private val prefs: SharedPreferences, val key: String, private val what: String, private val most: Int,
    private val json: (T) -> JSONObject, private val from: (JSONObject) -> T?,
) {
    val flow: MutableStateFlow<List<T>> = MutableStateFlow(read())
    val list: List<T> get() = flow.value

    private fun read(): List<T> {
        val text = prefs.getString(key, null) ?: return emptyList()
        var why: String? = null
        val out = try {
            val a = JSONArray(text)
            (0 until a.length()).mapNotNull { i ->
                try {
                    a.optJSONObject(i)?.let(from)
                } catch (e: Exception) {
                    why = e.message ?: e.javaClass.simpleName
                    null
                }
            }
        } catch (e: Exception) {
            why = e.message ?: e.javaClass.simpleName
            emptyList()
        }
        // Said once: the same text is found again at every start, until the test keeps a new result.
        why?.takeIf { prefs.getString("$key.unreadable", null) != text }?.let {
            prefs.edit().putString("$key.unreadable", text).apply()
            ApiLog.add("$what statistics couldn't be read in full (${it.take(120)}): kept aside on the phone, the list starts with ${count(out.size, "result")}", "Test", isProblem = true)
        }
        return out
    }

    /** One at a time (5.8.29): results of the phone and of the NAS kept at the same moment don't write each other away. */
    fun change(new: (List<T>) -> List<T>) = synchronized(this) {
        val l = new(flow.value)
        if (l != flow.value) {
            prefs.edit().putString(key, JSONArray(l.map(json)).toString()).apply()
            flow.value = l
        }
    }

    fun add(results: List<T>) { if (results.isNotEmpty()) change { (results + it).take(most) } }

    fun clear() = synchronized(this) {
        prefs.edit().remove(key).apply()
        flow.value = emptyList()
    }
}

/** ■ Stop and the open connection of a test running on the phone. */
internal class PhoneRun {
    @Volatile var stop = false
    @Volatile var client: DeviceClient? = null
}

/** The models ticked for a test ([kind]: "decision", "memory"…; ids), kept from run to run. */
fun Tests.ticked(kind: String): List<String> = prefs.getString("set_$kind.models", null).orEmpty().split('\n').filter { it.isNotBlank() }

fun Tests.setTicked(kind: String, ids: List<String>) = prefs.edit().putString("set_$kind.models", ids.joinToString("\n")).apply()

/**
 * A test on the phone begins: the Tiiny is taken for it (false, and said, when something else has it), loads wait, its
 * line says "Testing…" and the app keeps running with the screen off. [phoneEnds] gives it all back.
 */
internal fun Tests.phoneBegins(kind: String, label: String, line: MutableStateFlow<String?>, run: PhoneRun): Boolean {
    if (!deviceBusy.compareAndSet(false, true)) {
        note("The Tiiny is busy with a job: run the test when it's done.")
        return false
    }
    NpuGate.testing = true
    run.stop = false
    line.value = "Testing…"
    Background.set(app, kind, label)
    return true
}

internal fun Tests.phoneEnds(kind: String, run: PhoneRun) {
    run.stop = false
    run.client = null
    NpuGate.testing = false
    deviceBusy.value = false
    Background.set(app, kind, null)
}

/** A test of [models] on the phone from begin to end: [body] does the work off the main thread and gives the page its words. */
internal fun Tests.phoneTest(kind: String, name: String, models: List<ModelInfo>, line: MutableStateFlow<String?>, run: PhoneRun, body: (DeviceClient) -> String) {
    if (models.isEmpty() || isRunning(line.value) || !phoneBegins(kind, "$name · " + count(models.size, "model"), line, run)) return
    scope.launch {
        try {
            line.value = withContext(Dispatchers.IO) { body(client().also { run.client = it }) }
            phoneDone(name, line.value, run.stop)
        } catch (e: Exception) {
            line.value = "$name failed: ${e.message}"
            ApiLog.add("$name failed: ${e.message}", "Test", isProblem = true)
        } finally {
            phoneEnds(kind, run)
        }
    }
}

/**
 * Each of [models] in turn, loaded first (others make room and come back at the end). [alone]: [use] sees to the loading
 * itself, on an empty NPU, and everything loaded before comes back. [use] gets the model, "model 2 of 5, " for the line,
 * and when its turn began. The models that failed are named back; one a stop cut off isn't.
 */
internal fun Tests.eachModel(
    c: DeviceClient, models: List<ModelInfo>, name: String, line: MutableStateFlow<String?>, run: PhoneRun, alone: Boolean = false,
    use: (ModelInfo, String, Long) -> Unit,
): List<String> {
    val before = Tools.runningIds(c)
    val unloaded = LinkedHashSet<String>()
    val missed = ArrayList<String>()
    val p = Progress({ m, _ -> line.value = "Testing: $m…" }, { run.stop })
    try {
        for ((i, m) in models.withIndex()) {
            if (run.stop) break
            val at = if (models.size > 1) "model ${i + 1} of ${models.size}, " else ""
            val began = System.currentTimeMillis()
            try {
                if (!alone && m.id !in Tools.runningIds(c, log = false)) {
                    line.value = "Testing: ${at}loading ${m.name}…"
                    unloaded += Tools.makeRoom(c, m.id, p)
                }
                use(m, at, began)
            } catch (e: Exception) {
                // Stopped: the model it was on isn't kept (it didn't see every question); not a problem.
                if (!run.stop) { missed += m.name; ApiLog.add("$name, ${m.name}: ${e.message}", "Test", isProblem = true) }
            } finally {
                if (alone || m.id !in before) runCatching { Tools.stop(c, m.id) }
            }
        }
    } finally {
        // What was loaded before comes back (best effort).
        runCatching { Tools.loadBack(c, if (alone) before.toList() else unloaded.filter { it in before }, name) }
    }
    return missed
}

/** A test's closing words: stopped with [n] [done] ("model", "already through") kept, what [missed] and why ([how]), then its [summary]. */
internal fun closing(name: String, stopped: Boolean, n: Int, done: Pair<String, String>, missed: List<String>, how: String, summary: String): String =
    listOfNotNull(
        if (stopped) "$name: stopped by you." + (if (n > 0) " Kept: the ${count(n, done.first)} ${done.second}." else "") else null,
        if (missed.isNotEmpty()) "$how (see the log): ${missed.joinToString(", ")}." else null,
        if (stopped && n == 0) null else summary,
    ).joinToString("\n")

/** ■ Stop: the phone's test breaks off its request and ends; one followed on the NAS is stopped there. [say]: where the closing line doesn't. */
internal fun Tests.stopPhone(name: String, run: PhoneRun, say: Boolean = true) {
    run.stop = true
    stopOnNas(now = true)
    if (say) ApiLog.add("$name: stopped by you", "Test")
    run.client?.abortAll()
}

/** Kept with a result: the version each model was measured with, as the phone sees the models now. */
internal fun Tests.noteMeasured(kind: String, ids: List<String>) =
    noteVersions(ids.mapNotNull { id -> (installedModels + knownModels).firstOrNull { it.id == id }?.let { "$kind:${it.testKey}" to it.versionLabel } }.toMap())

/** "Temperature test · Arete", "Temperature test · 3 models": a test's title in the NAS's queue. */
internal fun titleOf(name: String, models: List<ModelInfo>) = "$name · " + if (models.size == 1) models[0].name else count(models.size, "model")
