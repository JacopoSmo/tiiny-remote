package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.127: no dialect in a set's translation task, a mark's reason kept, the tests' mark on a pick they confirm. */
class TranslationTaskTest {
    private fun t(id: String, overall: Double = Double.NaN, chat: Double = Double.NaN, code: Double = Double.NaN, tr: Double = Double.NaN,
        job: Double = Double.NaN, right: Double = Double.NaN) =
        RecRank.Tested(id, id.substringAfterLast('/'), overall, emptyMap(), chat, code, tr, right, 0.1, true, job, 20.0)

    @Test fun `a set's translation task is never a dialect, and the checker is told so`() {
        val p = QualityMath.freshPrompt(QualityMath.GRADED)
        assertTrue(QualityMath.TRANSLATION_RULE in p)
        assertTrue("never for a dialect" in p && "no single spelling" in p)
        assertTrue("asks for a dialect" in QualityMath.CHECK_HEAD && "one spelling or one wording" in QualityMath.CHECK_HEAD)
        // A renewal of other tasks doesn't speak of a translation task.
        assertFalse(QualityMath.TRANSLATION_RULE in QualityMath.freshPrompt(QualityMath.GRADED.filter { it.id != "translate" }))
    }

    @Test fun `the grader's reason is kept with the mark, cut to a line`() {
        val tasks = QualityMath.TASKS.map { it.id }
        val answers = tasks.flatMap { id -> listOf(QualityAnswer(id, "Big", "answer", 10.0), QualityAnswer(id, "Small", "answer", 4.0)) }
        val order = tasks.associateWith { listOf("Small", "Big") }
        val long = "x".repeat(500)
        val verdicts = tasks.associateWith { id -> if (id == "translate") "{\"A\": {\"score\": 2, \"why\": \"uses standard German, not the dialect\"}, \"B\": {\"score\": 8, \"why\": \"$long\"}}" else "{\"A\": {\"score\": 6}, \"B\": {\"score\": 8}}" }
        val recs = QualityMath.records(QualityRaw("Judge", answers, order, verdicts), 1L, "phone")
        val small = recs.first { it.model == "Small" }
        assertEquals(mapOf("translate" to "uses standard German, not the dialect"), small.whys)
        assertEquals(QualityMath.WHY_MOST, recs.first { it.model == "Big" }.whys.getValue("translate").length)
        // Kept through saving; a result from before has none.
        assertEquals(small.whys, QualityRecord.from(small.json()).whys)
        assertTrue(QualityRecord.from(JSONObject(small.json().toString()).apply { remove("whys") }).whys.isEmpty())
    }

    @Test fun `a pick the tests measured and left first carries their mark and their figures`() {
        val base = mapOf("chat" to listOf("a/Built"), "chatfast" to listOf("a/Fast"), "translate" to listOf("a/Built"), "decide" to listOf("a/D3"), "helper" to listOf("a/Help"), "code" to listOf("a/Untested"))
        val all = listOf(t("a/Built", 9.7, tr = 9.2), t("a/Fast", 9.3, chat = 25.0), t("a/Other", 9.8, chat = 21.0), t("a/D3", right = 0.9), t("a/Help", 8.9, job = 10.0))
        val picks = RecRank.picks(all, base, "the newest Quality set")
        assertTrue(picks.isEmpty()) // nothing beats a pick beyond the band
        val kept = RecRank.confirmed(all, base, "the newest Quality set", picks.keys)
        assertEquals(setOf("chat", "chatfast", "translate", "decide", "helper"), kept.keys)
        assertTrue(kept.values.all { it.tested })
        assertEquals("by your tests: 9.7 in the newest Quality set; none you tested is clearly better", kept.getValue("chat").why)
        assertTrue("in the Translate test" in kept.getValue("translate").why)
        assertEquals("by your tests: 25.0 tokens a second at 9.3 in the newest Quality set; none as good is clearly faster", kept.getValue("chatfast").why)
        assertTrue("90% right in the Decision test" in kept.getValue("decide").why)
        // Not measured (code: no result for its pick) and changed functions are not in it.
        assertNull(kept["code"])
        assertTrue(RecRank.confirmed(all, base, "x", setOf("chat")).keys.none { it == "chat" })
        // In the set as used: the same model, first, marked; the second chapter is for what isn't measured.
        val merged = RecRank.merge(listOf(Rec("chat", "a/Built", "9.9 on 25 Dec"), Rec("chat", "a/Second", "x")), kept)
        assertEquals(listOf("a/Built", "a/Second"), merged.map { it.id })
        assertTrue(merged[0].tested && "9.7" in merged[0].why)
        assertEquals(RecChapters.TESTS, RecChapters.of("chat", tested = true))
        assertFalse("agree" in RecChapters.AGREE)
    }

    @Test fun `a review's unanswered functions are looked at again, and a queued job's line is whole`() {
        assertEquals(setOf("image", "edit"), RecReview.missed(listOf("chat", "code", "image", "edit"), listOf(setOf("chat", "code"), setOf("chat"))))
        assertTrue(RecReview.missed(listOf("chat"), listOf(setOf("chat", "code"))).isEmpty())
        assertEquals(setOf("chat"), RecReview.missed(listOf("chat"), emptyList()))
    }

    @Test fun `the update check says why it wasn't put, without an address`() {
        assertTrue("doesn't take this network for your home network" in AskedOnce.notAsked(false, null))
        val failed = AskedOnce.notAsked(true, "The Tiiny at 192.168.45.47:5555 didn't answer in time")
        assertTrue("the request on port 5555 failed" in failed)
        assertFalse("192.168" in failed)
        assertTrue("gave no answer" in AskedOnce.notAsked(true, null))
        assertEquals("2.10.4", NasAgent.NEWEST)
    }
}
