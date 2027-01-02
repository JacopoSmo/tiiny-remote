package app.tiinyremote

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Kept test results (5.9.7): the seven lists are kept by one class now. The texts below are what the app up to 5.9.6
 * stored for these results, letter for letter: they must read as before, and be written back as they were.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class KeptResultsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val prefs = app.getSharedPreferences("kept-results", Context.MODE_PRIVATE)
    private val busy = MutableStateFlow(false)
    private val notes = ArrayList<String>()

    private fun tests() = Tests(app, CoroutineScope(Dispatchers.Unconfined), prefs, { DeviceClient("http://127.0.0.1:9", "") }, busy, { notes += it }, {}, { "" })

    @After fun tidy() { prefs.edit().clear().commit(); TranslateTop.ids = null; Recs.applyTests(emptyMap()); NpuGate.testing = false }

    private fun <T> asBefore(key: String, stored: String, results: List<T>, json: (T) -> JSONObject, read: (Tests) -> List<T>) {
        assertEquals(stored, JSONArray(results.map(json)).toString())
        prefs.edit().clear().putInt("translate_texts", TranslateTexts.VERSION).putBoolean("translate_es4", true).putString(key, stored).commit()
        assertEquals(results, read(tests()))
        assertEquals(stored, prefs.getString(key, null))
        assertFalse(prefs.contains("$key.unreadable"))
    }

    @Test fun speed() = asBefore(
        "speed_history",
        """[{"at":1767000000001,"big":"Big","small":"Small","runs":3,"big_rate":20.5,"small_rate":60.25,"both":1.3,"helper":1.1,"outliers":1,"by":"nas","note":"NPU fault","small_job":4.5,"took":90.5,"prefix_chars":20000,"small_prefix_cold":2.5},""" +
            """{"at":1767000000000,"big":"Big","small":"Small","runs":1,"big_rate":20.5,"small_rate":60.25,"both":1.3,"outliers":0,"by":"phone"}]""",
        listOf(
            SpeedRecord(1767000000001, "Big", "Small", 3, 20.5, 60.25, 1.3, 1.1, 1, smallJob = 4.5, by = "nas", note = "NPU fault", took = 90.5, prefixChars = 20000, smallPrefixCold = 2.5),
            SpeedRecord(1767000000000, "Big", "Small", 1, 20.5, 60.25, 1.3, Double.NaN, 0),
        ), SpeedRecord::json,
    ) { it.speedHistory.value }

    @Test fun quality() = asBefore(
        "quality_history",
        """[{"at":1767000000000,"model":"M","judge":"J","average":7.5,"secs":12.25,"by":"nas","set":"reference2","tasks":{"letter":8.5,"sum":6.5},"no_think":["sum"],"cut":["letter"],"tool_rule":2,"whys":{"sum":"One step wrong"}}]""",
        listOf(QualityRecord(1767000000000, "M", "J", 7.5, 12.25, mapOf("letter" to 8.5, "sum" to 6.5), "nas", set = "reference2", noThink = setOf("sum"), cut = setOf("letter"), toolRule = true, whys = mapOf("sum" to "One step wrong"))),
        QualityRecord::json,
    ) { it.qualityHistory.value }

    @Test fun decision() = asBefore(
        "decision_history",
        """[{"at":1767000000000,"id":"a\/M","name":"M","kind":"classify","right":27,"asked":30,"failed":1,"easy":8,"wrong":1,"by":"nas","answered":0,"v":2,"median":0.75,"npu":4.5,"took":31.5,"p_right":9,"p_asked":10,"p_lost":1,"p_misses":["Which year?"]}]""",
        listOf(DecisionRecord(1767000000000, "a/M", "M", "classify", 27, 30, 0.75, 1, 4.5, easySent = 8, wrongSent = 1, by = "nas", v = 2, took = 31.5, passRight = 9, passAsked = 10, passLost = 1, passMisses = listOf("Which year?"))),
        DecisionRecord::json,
    ) { it.decisionHistory.value }

    @Test fun temperature() = asBefore(
        "temp_history",
        """[{"at":1767000000000,"id":"a\/M","name":"M","os":"0.1.65","verdict":"works","cached":4000,"prompt":5000,"report":"The report","by":"phone","think":0.93,"answer":0.7,"one_short":9.5,"add_short":1.5,"took":120.5,"rights":"3\/2\/3 of 3","stops":true,"continues":false}]""",
        listOf(TempRecord(1767000000000, "a/M", "M", "0.1.65", 0.93, 0.7, "works", true, false, 9.5, 1.5, Double.NaN, Double.NaN, 4000, 5000, "The report", took = 120.5, rights = "3/2/3 of 3")),
        TempRecord::json,
    ) { it.tempHistory.value }

    @Test fun memory() = asBefore(
        "mem_history",
        """[{"at":1767000000000,"id":"a\/M","name":"M","os":"0.1.65","by":"nas","note":"","total":49024.5,"base":10.5,"loaded":5000.5,"work":6000.5,"after":5500.5,"load_s":12.5,"took":60.5,"registered":11.5}]""",
        listOf(MemRecord(1767000000000, "a/M", "M", "0.1.65", "nas", 49024.5, 10.5, 5000.5, 6000.5, Double.NaN, 5500.5, 12.5, Double.NaN, Double.NaN, 60.5, 11.5)),
        MemRecord::json,
    ) { it.memHistory.value }

    @Test fun reuse() = asBefore(
        "reuse_history",
        """[{"at":1767000000000,"id":"a\/M","name":"M","os":"","by":"phone","prompt":5000,"cached":4800,"cold_s":30.5,"warm_s":2.5,"took":40.5}]""",
        listOf(ReuseRecord(1767000000000, "a/M", "M", "", "phone", 5000, 4800, 30.5, 2.5, 40.5)), ReuseRecord::json,
    ) { it.reuseHistory.value }

    @Test fun translate() = asBefore(
        "translate_history",
        """[{"at":1767000000000,"id":"a\/M","name":"M","os":"0.1.65","by":"nas","from":"English","to":"German","marks":[9.5,8.5,null,7.5,6.5],"judge":"J","judge_id":"b\/J","took":10.5,"graded_s":20.5}]""",
        listOf(TranslateRecord(1767000000000, "a/M", "M", "0.1.65", "nas", "English", "German", listOf(9.5, 8.5, Double.NaN, 7.5, 6.5), "J", "b/J", 10.5, 20.5)),
        TranslateRecord::json,
    ) { it.translateHistory.value }

    // ---- the list itself

    private data class Item(val n: Int)
    private fun list(most: Int = 3) = KeptList(prefs, "items", "Item", most, { i: Item -> JSONObject().put("n", i.n) }) { o -> Item(o.getInt("n")) }

    @Test fun theNewestStayAndAreThereAgainAfterAStart() {
        val l = list()
        l.add(listOf(Item(2), Item(1)))
        l.add(emptyList())
        l.add(listOf(Item(4), Item(3)))
        assertEquals(listOf(4, 3, 2), l.list.map { it.n })
        assertEquals(l.list, list().list)
        l.clear()
        assertEquals(emptyList<Item>(), list().list)
        assertFalse(prefs.contains("items"))
    }

    @Test fun whatCannotBeReadIsKeptAsideAndTheRestStays() {
        val stored = """[{"n":5},{"m":6},{"n":7}]"""
        prefs.edit().putString("items", stored).commit()
        val l = list()
        assertEquals(listOf(5, 7), l.list.map { it.n })
        l.add(listOf(Item(8)))
        assertEquals(listOf(8, 5, 7), list().list.map { it.n })
        assertEquals(stored, prefs.getString("items.unreadable", null))
    }

    @Test fun aTextThatIsNoListIsKeptAsideWhole() {
        prefs.edit().putString("items", "[{\"n\":").commit()
        assertEquals(emptyList<Item>(), list().list)
        assertEquals("[{\"n\":", prefs.getString("items.unreadable", null))
    }

    // ---- the ticked models, a run's frame and its closing words

    @Test fun theTickedModelsStandWhereTheyStood() {
        prefs.edit().putString("set_memory.models", "a/One\nb/Two").putString("set_truth.models", "").commit()
        val t = tests()
        assertEquals(listOf("a/One", "b/Two"), t.ticked("memory"))
        assertEquals(emptyList<String>(), t.ticked("truth"))
        t.setTicked("reuse", listOf("c/Three", "d/Four"))
        assertEquals("c/Three\nd/Four", prefs.getString("set_reuse.models", null))
    }

    @Test fun aRunTakesTheTiinyAndGivesItBack() {
        val t = tests()
        val run = PhoneRun()
        val line = MutableStateFlow<String?>(null)
        assertTrue(t.phoneBegins("memory", "Memory test · 1 model", line, run))
        assertTrue(busy.value && NpuGate.testing && isRunning(line.value))
        // A second test meanwhile: refused and said, and nothing of its own begins.
        val other = MutableStateFlow<String?>(null)
        assertFalse(t.phoneBegins("reuse", "Reuse check · 1 model", other, PhoneRun()))
        assertNull(other.value)
        assertEquals(1, notes.size)
        run.stop = true
        t.phoneEnds("memory", run)
        assertFalse(busy.value || NpuGate.testing || run.stop)
        assertNull(run.client)
    }

    @Test fun theClosingWords() {
        val kept = "model" to "already through"
        assertEquals("M: 9 GB", closing("Memory test", false, 1, kept, emptyList(), "Not measured", "M: 9 GB"))
        assertEquals("Not measured (see the log): N.\nM: 9 GB", closing("Memory test", false, 1, kept, listOf("N"), "Not measured", "M: 9 GB"))
        assertEquals("Memory test: stopped by you. Kept: the 1 model already through.\nM: 9 GB", closing("Memory test", true, 1, kept, emptyList(), "Not measured", "M: 9 GB"))
        assertEquals("Memory test: stopped by you.", closing("Memory test", true, 0, kept, emptyList(), "Not measured", "no model").trim())
    }
}
