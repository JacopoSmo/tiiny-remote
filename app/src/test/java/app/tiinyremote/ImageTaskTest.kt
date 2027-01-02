package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.101: an image to read, a second model that checks new tasks, a longer Temperature task, how fast a long prompt is read. */
class ImageTaskTest {
    @Test fun theImageIsAPngWithThreeRedSquares() {
        val png = QualityImage.png(5830, 3, 4)
        assertEquals(listOf(0x89, 0x50, 0x4E, 0x47), png.take(4).map { it.toInt() and 0xFF })
        assertTrue(png.size in 500..20_000)
        val px = QualityImage.pixels(5830, 3, 4)
        fun count(r: Int, g: Int, b: Int) = (0 until px.size / 3).count { px[it * 3] == r.toByte() && px[it * 3 + 1] == g.toByte() && px[it * 3 + 2] == b.toByte() }
        assertEquals(3 * 40 * 40, count(215, 40, 40))          // three red squares of 40 × 40
        assertTrue(count(40, 80, 215) in 4 * 1100..4 * 1300)   // four blue circles (π × 20² ≈ 1,257 each)
        assertTrue(count(0, 0, 0) > 10_000)                    // the digits
        val row = QualityImage.row(3, 4)
        assertEquals(3, row.count { it }); assertEquals(4, row.count { !it })
        assertTrue(row.take(3) != listOf(true, true, true))    // not all of one kind first
        assertTrue(QualityImage.url(QualityImage.REFERENCE).startsWith("data:image/png;base64,iVBOR"))
        assertEquals("", QualityImage.url("nothing"))
    }

    @Test fun theImageTaskIsCheckedAndSentWithItsImage() {
        val t = QualityMath.TASKS.single { it.id == "image" }
        assertEquals(QualityImage.REFERENCE, t.image)
        assertEquals(10, QualityCheck.score(t.check, "5833")!!.first)
        assertEquals(2, QualityCheck.score(t.check, "5830")!!.first)   // the shapes ignored
        assertEquals(2, QualityCheck.score(t.check, "5837")!!.first)   // every shape counted
        val sent = QualityMath.tasksJson(listOf(t, QualityMath.TASKS.first())).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        assertTrue(sent[0].getString("image").startsWith("data:image/png;base64,"))
        assertEquals(QualityMath.NOT_ASKED, sent[0].getString("not_asked"))
        assertFalse(sent[1].has("image"))
        assertTrue(QualityMath.TASKS.count { it.image.isNotBlank() } == 1)
    }

    // A model that doesn't see images isn't asked: no grade for that task, nothing missing, its average from the rest.
    @Test fun aModelThatSeesNoImagesHasNoGradeForIt() {
        val tasks = listOf(QualityTask("n", "Number", "p", "r", check = "number=7"), QualityTask("image", "Reading an image", "p", "r", check = "number=5833", image = "5830:3:4"))
        val answers = listOf(
            QualityAnswer("n", "Sees", "7", 2.0), QualityAnswer("image", "Sees", "5833", 4.0),
            QualityAnswer("n", "Blind", "7", 2.0), QualityAnswer("image", "Blind", QualityMath.NOT_ASKED, 0.0),
        )
        val raw = QualityCheck.apply(QualityRaw("checked", answers, emptyMap(), emptyMap()), tasks)
        val scores = QualityMath.analyze(raw, tasks).associateBy { it.model }
        assertEquals(10.0, scores.getValue("Sees").perTask.getValue("image"), 0.0)
        assertTrue(scores.getValue("Blind").perTask.getValue("image").isNaN())
        assertEquals(10.0, scores.getValue("Blind").average, 0.0)
        assertEquals(2.0, scores.getValue("Blind").secs, 0.0)       // the mark's 0 s doesn't count
        assertEquals(emptyList<Pair<String, String>>() to emptyList<String>(), QualityMath.missing(raw, tasks))
    }

    @Test fun theWriterSeesTheLastResultsAndASecondModelChecks() {
        val p = QualityMath.freshPrompt(QualityMath.GRADED, mapOf("summary" to (9.6 to 9), "code" to (7.25 to 1)))
        assertTrue("[last time: 9.6 of 10 on average, 9 models]" in p)
        assertTrue("1 model]" in p && "put most of the new difficulty there" in p)
        assertFalse("last time" in QualityMath.freshPrompt(QualityMath.GRADED))
        val c = QualityMath.parseCheck("<think>hm</think>[{\"id\": \"Summary\", \"ok\": true, \"why\": \"fine\"}, {\"id\": \"code\", \"ok\": false, \"why\": \"the rubric's answer is wrong\"}, {\"id\": \"x\"}]")
        assertEquals(true to "fine", c["summary"])
        assertEquals(false, c.getValue("code").first)
        assertFalse("x" in c)                                  // no yes/no: counts as not checked
        assertTrue(QualityMath.parseCheck("looks good to me").isEmpty())
        assertTrue(QualityMath.checkPrompt("<think>a</think>[1]").endsWith("The tasks:\n[1]"))
    }

    @Test fun theTemperatureTestHasALongerTask() {
        fun right2(answer: String) = Regex(TempTest.RIGHT_2).containsMatchIn(answer) // as the test asks it, on the phone and on the NAS
        assertTrue(right2("So last week's profit was\n230 francs")); assertTrue(right2("**230**"))
        assertFalse(right2("1,230")); assertFalse(right2("230.50")); assertFalse(right2("2300"))
        // 7 chairs and 8 tables: the figures of the task as they are in the app.
        assertEquals(230, 7 * 80 + 8 * 140 - (7 * 25 + 8 * 45) - 61 * 15)
        assertEquals(15, 7 + 8); assertEquals(61, 7 * 3 + 8 * 5)
        assertEquals(listOf(TempTest.SHORT, TempTest.LONG, TempTest.HARD), TempTest.TASKS.map { it.name })
        val spec = TempTest.spec(emptyList())
        assertEquals(3, spec.getJSONArray("tasks").length())
        assertEquals(TempTest.RIGHT_2, spec.getJSONArray("tasks").getJSONObject(2).getString("right"))
        assertEquals(2, spec.getJSONArray("phases").length())   // what an agent before 2.9.40 asks
        fun run(s: Double, ok: Boolean, thought: Boolean = false) = TempTest.Run(s, ok, reasoning = "because", thought = thought)
        val phases = TempTest.TASKS.mapIndexed { i, t -> TempTest.Phase(t.name, run(10.0, true), run(6.0, false), run(7.0, i != 2), run(5.0, true)) }
        val r = TempTest.build("Q/M", "M", 0.9, 0.7, phases, stopped = false, at = 1L)
        assertEquals("works", r.verdict)
        assertEquals(10.0, r.oneHard, 0.0); assertEquals(3.0, r.addHard, 0.0)
        assertEquals("3/2/3 of 3", r.rights)
        assertTrue("Right answers: one request 3 of 3 · split, continued 2 of 3 · split, handed over 3 of 3." in r.report)
        assertTrue("on the longer task" in r.line() && "right 3/2/3 of 3" in r.line())
        assertEquals(r, TempRecord.from(r.json()))
    }

    @Test fun howFastALongPromptIsRead() {
        assertEquals(3000.0, SpeedMath.reads(24_000, 8.0), 0.0)
        assertTrue(SpeedMath.reads(0, 8.0).isNaN()); assertTrue(SpeedMath.reads(24_000, Double.NaN).isNaN())
        assertEquals("3.0k characters/s", SpeedMath.readsText(3000.0)); assertEquals("800 characters/s", SpeedMath.readsText(800.0))
        assertTrue("first word 8.0 s fresh (it reads 3.0k characters/s)" in SpeedMath.prefixText(PrefixCheck("m", 24_000, 8.0, 1.2, 1.4)))
        val rec = SpeedRecord(1L, "Big", "Small", 1, 20.0, 40.0, 10.0, 0.0, 0, prefixCold = 8.0, prefixSame = 1.2, prefixChars = 24_000, smallPrefixCold = 4.0)
        assertEquals(rec, SpeedRecord.from(rec.json()))
        val before = SpeedRecord(2L, "Big", "Small", 1, 20.0, 40.0, 10.0, 0.0, 0, prefixCold = 9.0, prefixSame = 1.2)   // kept before 5.8.101
        assertTrue(SpeedRecord.from(before.json()).bigReads.isNaN())
        val pair = PairStats.of(listOf(rec, before)).single()
        assertEquals(8.5, pair.longStart, 0.0)
        assertEquals(3000.0, pair.bigReads, 0.0); assertEquals(6000.0, pair.smallReads, 0.0)
    }

    @Test fun aSecondTestForNowIsSaidToWaitOnTheNas() {
        assertTrue("🌙 Added to tonight's queue on the NAS: x.".isQueued())
        assertTrue("$QUEUED_BEHIND: Reuse check · 1 model. It starts when that one is done.".isQueued())
        assertFalse("Testing on the NAS…".isQueued())
    }
}
