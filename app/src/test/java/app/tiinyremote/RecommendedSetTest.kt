package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.113: 32 functions, tests win (RecRank), your own marks, harder checked tasks. */
class RecommendedSetTest {
    private fun t(id: String, overall: Double = Double.NaN, chat: Double = Double.NaN, code: Double = Double.NaN, tr: Double = Double.NaN,
        tasks: Map<String, Double> = emptyMap(), job: Double = Double.NaN, npu: Double = 50.0, right: Double = Double.NaN, fits: Boolean = false) =
        RecRank.Tested(id, id.substringAfterLast('/'), overall, tasks, chat, code, tr, right, 0.1, fits, job, npu)

    @Test fun `thirty-three functions, seven of them kept loaded`() {
        assertEquals(33, Recs.TASKS.size) // 33 since 5.8.126: Scientific work
        assertEquals(33, Recs.TASKS.map { it.key }.toSet().size)
        assertEquals(setOf("decide", "helper", "ocr", "transcribe", "speechfast", "embed", "rerank"), Recs.TASKS.filter { it.kept }.map { it.key }.toSet())
        // Every function has a pick in the built-in set, GLM-OCR is none, and no pick is a model made to drop its safety training.
        val picks = Recs.basePicks()
        for (task in Recs.TASKS) assertTrue(task.key, picks[task.key].orEmpty().isNotEmpty())
        assertTrue(picks.values.flatten().none { "GLM-OCR" in it || Regex("(?i)abliterat|heretic|uncensor").containsMatchIn(it) })
        assertEquals("Qwen/Qwen4-35B-A3B", picks.getValue("chatfast")[0])
        assertEquals("vllm-sr/d3-lite", picks.getValue("decide")[0])
        // Every function the tests rank is a function, and every review round's function is one too.
        assertTrue(Recs.TASKS.map { it.key }.containsAll(RecRank.RANKED))
        // Each in exactly one (5.9.4: Vectorise was in none, so no review ever asked about it).
        assertEquals(Recs.TASKS.map { it.key }.sorted(), Recs.ROUNDS.flatMap { it.first }.sorted())
    }

    /** The Store files the SVG model with the chat models that see: it is asked about with the images, once. */
    @Test fun `the model that draws is looked at, and recommended where it is picked`() {
        fun shop(id: String, type: String) = StoreModel(id, id.substringAfterLast('/'), type, "0.5B", 10.0, 0L, "", "", "", emptyList(), false, "", null)
        val svg = shop("baidu/Unlimited-SVG", "Image-Text-to-Text")
        val eyes = shop("a/Sees", "Image-Text-to-Text")
        assertTrue("vector" in Recs.ROUNDS.single { it.second(svg) }.first)
        assertTrue("chat" in Recs.ROUNDS.single { it.second(eyes) }.first)
        assertEquals(listOf("vector"), Recs.tasksFor("vectorise"))
        // Every one of Create's tools whose function has a pick says which (sorting a text is no such function).
        for (tool in TOOLS) if (tool.id != "classify") assertTrue(tool.id, Recs.tasksFor(tool.id).any { t -> Recs.TASKS.any { it.key == t } })
    }

    @Test fun `a tested model wins only over a tested pick, and only beyond the band`() {
        val base = mapOf("chat" to listOf("a/Built", "a/Second"))
        // The set's pick wasn't tested: it stays, whatever else was measured.
        assertTrue(RecRank.picks(listOf(t("a/Other", 9.9)), base, "x").isEmpty())
        // Within the band: it stays.
        assertTrue(RecRank.picks(listOf(t("a/Built", 9.5), t("a/Other", 9.8)), base, "x").isEmpty())
        // Beyond it: the tested one is first, and says why.
        val won = RecRank.picks(listOf(t("a/Built", 9.0), t("a/Other", 9.8)), base, "the Reference test").getValue("chat")
        assertEquals("a/Other", won.id)
        assertTrue(won.tested && "9.8 in the Reference test" in won.why && "Built: 9.0" in won.why)
        // 5.8.114 (his choice): every tested model counts, also one with "abliterated", "heretic" or "uncensored" in its id.
        assertEquals("a/Other-abliterated", RecRank.picks(listOf(t("a/Built", 9.0), t("a/Other-abliterated", 9.9)), base, "x").getValue("chat").id)
    }

    @Test fun `the fast functions go by speed among the models close to the best`() {
        val base = mapOf("chatfast" to listOf("a/Built"), "code" to listOf("a/Built"))
        val built = t("a/Built", 9.1, chat = 21.5, code = 35.0, tasks = mapOf("code" to 9.0, "trace" to 10.0))
        // Faster and close in quality: it wins both.
        val fast = t("a/Fast", 9.5, chat = 25.0, code = 50.7, tasks = mapOf("code" to 10.0, "trace" to 10.0))
        val p = RecRank.picks(listOf(built, fast), base, "x")
        assertEquals("a/Fast", p.getValue("chatfast").id)
        assertEquals("a/Fast", p.getValue("code").id)
        // Faster but far behind in quality: no.
        assertTrue(RecRank.picks(listOf(built, t("a/Weak", 7.0, chat = 40.0)), base, "x").isEmpty())
        // Only a little faster: the set's pick stays.
        assertTrue(RecRank.picks(listOf(built, t("a/Bit", 9.1, chat = 22.5)), base, "x").isEmpty())
    }

    @Test fun `one model serves neighbouring functions where it is as good`() {
        val base = mapOf("chat" to listOf("a/Chat"), "tools" to listOf("a/Old"))
        val all = listOf(
            t("a/Chat", 9.9, tasks = mapOf("toolcall" to 10.0, "tools" to 9.5, "notool" to 10.0)),
            t("a/Old", 8.0, tasks = mapOf("toolcall" to 4.0, "tools" to 9.0, "notool" to 10.0)),
            t("a/Best", 9.0, tasks = mapOf("toolcall" to 10.0, "tools" to 10.0, "notool" to 10.0)),
        )
        // a/Best is best at tools by a hair; the chat pick is within the band, so it serves tools too.
        assertEquals("a/Chat", RecRank.picks(all, base, "x").getValue("tools").id)
    }

    @Test fun `the kept-loaded functions have a floor`() {
        val base = mapOf("decide" to listOf("a/d3"), "helper" to listOf("a/Helper"))
        val d3 = t("a/d3", right = 16.0 / 18, fits = true, npu = 7.0)
        // More right but too big to keep loaded: no.
        assertTrue(RecRank.picks(listOf(d3, t("a/Big", right = 1.0, fits = false)), base, "x").isEmpty())
        assertEquals("a/Small", RecRank.picks(listOf(d3, t("a/Small", right = 1.0, fits = true, npu = 5.0)), base, "x").getValue("decide").id)
        val helper = t("a/Helper", 9.0, job = 12.0, npu = 24.0)
        // Quicker but under the floor, or too big: no. Quicker, good and small: yes.
        assertTrue(RecRank.picks(listOf(helper, t("a/Poor", 6.4, job = 5.0, npu = 25.0), t("a/Huge", 9.5, job = 5.0, npu = 49.0)), base, "x").isEmpty())
        assertEquals("a/Quick", RecRank.picks(listOf(helper, t("a/Quick", 8.9, job = 8.0, npu = 20.0)), base, "x").getValue("helper").id)
    }

    @Test fun `a tested pick stands first and the set keeps its size`() {
        val set = listOf(Rec("chat", "a", "x"), Rec("chat", "b", "y"), Rec("ocr", "o", "z"))
        assertEquals(set, RecRank.merge(set, emptyMap()))
        val m = RecRank.merge(set, mapOf("chat" to Rec("chat", "c", "by your tests", tested = true)))
        assertEquals(listOf("c", "a", "o"), m.map { it.id })
        // The second pick put first isn't listed twice.
        assertEquals(listOf("b", "a", "o"), RecRank.merge(set, mapOf("chat" to Rec("chat", "b", "w", tested = true))).map { it.id })
        assertEquals(mapOf("image" to 6.0, "ledger" to 10.0), RecRank.fold(mapOf("q_image" to 10.0, "image" to 2.0, "q_ledger" to 10.0, "x" to Double.NaN)))
        assertEquals(2.5, RecRank.middle(listOf(4.0, 1.0, Double.NaN, 2.0, 3.0)), 1e-9)
    }

    @Test fun `your marks are counted per model and the newest are kept`() {
        val o = JSONObject()
        for (i in 1..6) o.put("e$i", JSONObject().put("v", if (i % 3 == 0) -1 else 1).put("m", if (i <= 4) "m/A" else "m/B").put("at", i.toLong()))
        assertEquals(3 to 1, Ratings.count(o, "m/A"))
        assertEquals(1 to 1, Ratings.count(o, "m/B"))
        assertEquals(0 to 0, Ratings.count(o, "m/C"))
        val kept = Ratings.trim(o, 2)
        assertEquals(setOf("e5", "e6"), kept.keys().asSequence().toSet())
    }

    @Test fun `the harder checked tasks hold their own right answers`() {
        val requests = HashSet<String>()
        for (seed in 0L until 120L) {
            val tasks = QualityGen.tasks(seed).associateBy { it.id }
            // Two legs: the minutes moving are the two rides less their stops and the delay; the wait isn't in them.
            val j = tasks.getValue("q_journey")
            val c = Regex("(\\d\\d?):(\\d\\d)").findAll(j.prompt).map { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }.toList()
            val n = Regex("stops (\\d+) times for (\\d+) minutes").findAll(j.prompt).map { it.groupValues[1].toInt() * it.groupValues[2].toInt() }.toList()
            val delay = Regex("for (\\d+) more minutes").find(j.prompt)!!.groupValues[1].toInt()
            assertEquals(4, c.size)
            assertEquals("number=${(c[1] - c[0] - n[0]) + (c[3] - c[2] - n[1] - delay)}", j.check)
            assertTrue(c[0] < c[1] && c[1] < c[2] && c[2] < c[3] && c[3] < 24 * 60)
            // Three phases: the tank is full at the time checked, to the litre.
            val k = tasks.getValue("q_tank")
            val v = Regex("holds (\\d+) litres and has (\\d+) litres.*?with (\\d+) litres a minute.*?drains (\\d+) litres.*?loses (\\d+) litres", RegexOption.DOT_MATCHES_ALL).find(k.prompt)!!.groupValues.drop(1).map { it.toInt() }
            val times = Regex("(\\d\\d?):(\\d\\d)").findAll(k.prompt).map { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }.toList()
            val end = k.check.removePrefix("time=").split(':').let { it[0].toInt() * 60 + it[1].toInt() }
            assertEquals(v[0], v[1] + (v[2] - v[3]) * (times[1] - times[0]) + v[2] * (times[2] - times[1]) + (v[2] - v[4]) * (end - times[2]))
            assertTrue(end > times[2] && end < 24 * 60)
            // The east gate keeps its first code: the newest number in the notes is the wrong one.
            val g = tasks.getValue("q_needle")
            val east = g.check.removePrefix("number=")
            val notes = Regex("Note (\\d+): (the code for the east gate is (\\d+), and the code for the west gate is (\\d+)|correction to note (\\d+): since Monday both gates open with (\\d+)|correction to note (\\d+): that was wrong for the east gate)").findAll(g.prompt).toList()
            assertEquals(3, notes.size)
            assertEquals(east, notes[0].groupValues[3])
            assertEquals(notes[0].groupValues[1], notes[1].groupValues[5])
            assertEquals(notes[1].groupValues[1], notes[2].groupValues[7])
            assertEquals(3, setOf(east, notes[0].groupValues[4], notes[1].groupValues[6]).size)
            assertEquals(10, QualityCheck.score(g.check, east)!!.first)
            assertEquals(2, QualityCheck.score(g.check, notes[1].groupValues[6])!!.first)
            assertTrue(g.prompt.length in 8_000..16_000)
            requests += tasks.getValue("q_notool").prompt.substringAfter("The request:")
        }
        assertTrue(requests.size >= 6)
        assertFalse(requests.any { Regex("(?i)weather|timer|currency").containsMatchIn(it) })
        // The Reference's own long text is as it was.
        assertTrue("since Monday the east gate opens with 7281" in QualityMath.gateNotes())
        assertNull(Recs.TASKS.firstOrNull { it.key == "glm" })
    }
}
