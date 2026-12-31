package app.tiinyremote

import android.content.Context
import androidx.compose.runtime.Composable

/**
 * Where each test runs when the NAS agent is set up (5.8.90): on the NAS agent (as always until now) or on this
 * phone, chosen per test and remembered. Until 5.8.89 a set-up agent took every test, and the phone couldn't be
 * chosen. 🌙 Tonight is the NAS's either way.
 */
object TestWhere {
    private val chosen = androidx.compose.runtime.mutableStateMapOf<String, String>()
    @Volatile private var store: android.content.SharedPreferences? = null

    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences("test_where", Context.MODE_PRIVATE)
        store = p
        chosen.clear()
        for ((k, v) in p.all) if (v is String) chosen[k] = v
    }

    /** Does the test [kind] run on the NAS? Only with the agent set up ([ready]), and unless the phone was chosen. */
    fun nas(kind: String, ready: Boolean): Boolean = ready && chosen[kind] != "phone"

    fun set(kind: String, where: String) {
        chosen[kind] = where
        store?.edit()?.putString(kind, where)?.apply()
    }
}

/**
 * The log's line for a changed "Runs on". [shared] (5.8.165): the other tests the choice goes for too ("the Quality and
 * Science tests"): the Quality, Science and Truth tests share one, and the line named the Quality test whichever part
 * it was changed in.
 */
internal fun runsOnSaid(title: String, nas: Boolean, shared: String = ""): String =
    "$title: runs on " + (if (nas) "the NAS agent" else "this phone") + " from now on" + (if (shared.isBlank()) "" else ", with $shared") + " (chosen by you)"

/** "Runs on: NAS agent / This phone" for the test [kind]; nothing without a set-up agent (the phone it is). */
@Composable
internal fun RunsOnChoice(kind: String, title: String, ready: Boolean, shared: String = "") {
    if (!ready) return
    SettingDropdown("Runs on", listOf("nas" to "NAS agent", "phone" to "This phone"), if (TestWhere.nas(kind, true)) "nas" else "phone") {
        if (it != (if (TestWhere.nas(kind, true)) "nas" else "phone")) {
            TestWhere.set(kind, it)
            ApiLog.add(runsOnSaid(title, it == "nas", shared), "Test")
        }
    }
}

/** A run button's changing part ("about 3 min" of "Generate  ·  about 3 min"): shown beside the pictogram when the words are hidden. */
internal fun runTag(label: String): String? = when {
    "  ·  " in label -> label.substringAfter("  ·  ").trim()
    "  (" in label && label.endsWith(")") -> label.substringAfter("  (").dropLast(1).trim()
    else -> null
}?.takeIf { it.isNotBlank() }
