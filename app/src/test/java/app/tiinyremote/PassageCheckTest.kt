package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.116: the decision model's check of a project's passages (PassageCheck). */
class PassageCheckTest {
    @Test fun `the set is sixteen pairs, half of them helping`() {
        assertEquals(16, PassageCheck.SET.size)
        assertEquals(8, PassageCheck.SET.count { it.helps })
        // Each question stands twice: once with a passage that helps, once with one that doesn't.
        assertTrue(PassageCheck.SET.groupBy { it.question }.values.all { l -> l.size == 2 && l.count { it.helps } == 1 })
        assertTrue(PassageCheck.SET.all { PassageCheck.state(it.question, it.passage).length < 2100 })
    }

    @Test fun `a passage goes only at a clear no, and two always stay`() {
        // 0.25 or less: goes. An unsure no (0.4) and no answer at all stay.
        assertEquals(listOf(0, 2, 3), PassageCheck.keep(listOf(0.9, 0.2, 0.4, null)))
        assertEquals(listOf(0, 1, 2), PassageCheck.keep(listOf(0.9, 0.6, 0.26)))
        // Every one a clear no: the two likeliest stay, in their order.
        assertEquals(listOf(1, 3), PassageCheck.keep(listOf(0.05, 0.2, 0.1, 0.15)))
        assertEquals(listOf(0, 2), PassageCheck.keep(listOf(0.9, 0.1, 0.2)))
        assertEquals(listOf(0), PassageCheck.keep(listOf(0.1)))
        assertTrue(PassageCheck.keep(emptyList()).isEmpty())
    }

    @Test fun `fourteen right and at most one helpful passage lost`() {
        assertTrue(PassageCheck.passed(14, 16, 1))
        assertTrue(PassageCheck.passed(16, 16, 0))
        assertFalse(PassageCheck.passed(13, 16, 0))
        assertFalse(PassageCheck.passed(14, 16, 2))
        assertFalse(PassageCheck.passed(14, 0, 0)) // never asked
        val r = DecisionRecord(1L, "v/d3", "d3", "classify", 16, 18, 0.1, 0, 7.0, passRight = 15, passAsked = 16, passLost = 0)
        assertNull(PassageCheck.whyNot(r))
        assertTrue("project search: 15 of 16 right, 0 helpful called no (passed)" in r.line())
        assertTrue("hasn't been asked" in PassageCheck.whyNot(r.copy(passAsked = 0))!!)
        assertTrue("didn't pass" in PassageCheck.whyNot(r.copy(passRight = 12))!!)
        // Kept and read back; a result from before has none.
        assertEquals(r, DecisionRecord.from(r.json()))
        assertEquals(0, DecisionRecord.from(r.copy(passAsked = 0, passRight = 0).json()).passAsked)
        assertFalse("project search" in r.copy(passAsked = 0).line())
    }

    @Test fun `the NAS is told the pairs as the app sends them`() {
        val spec = DecisionTest.spec(emptyList())
        assertEquals(16, spec.getJSONArray("passages").length())
        assertEquals(PassageCheck.GOES_AT, spec.getDouble("passage_goes_at"), 0.0)
        assertEquals(PassageCheck.INSTRUCTIONS, spec.getString("passage_instructions"))
        assertEquals(30, spec.getJSONArray("routes").length())
        assertEquals(RouteCheck.LEAVE_AT, spec.getDouble("route_leave_at"), 0.0)
        assertEquals(setOf("web", "files", "nothing"), spec.getJSONObject("route_criteria").keys().asSequence().toSet())
    }

    @Test fun `the grader menu goes by result, then A to Z`() {
        fun row(n: String, on: Boolean = false) = GraderList.Row("v/$n", n, on)
        val o = GraderList.options(
            graded = listOf(row("Daisy", true) to 9.9, row("Arete") to 9.8), where = "the newest Quality set",
            rest = listOf(row("qwen"), row("Arete"), row("Daisy", true), row("Gemma")), translate = mapOf("v/Arete" to 9.2, "v/qwen" to 7.0), chosen = "v/Arete",
        )
        assertEquals(listOf(
            MENU_HEADING to "By the newest Quality set, best first",
            "v/Daisy" to "☐ ● Daisy$MENU_TAIL · 9.9",
            "v/Arete" to "☑ Arete$MENU_TAIL · 9.8 / 9.2",
            MENU_HEADING to GraderList.UNTESTED,
            "v/Gemma" to "☐ Gemma",
            "v/qwen" to "☐ qwen$MENU_TAIL · — / 7.0",
            MENU_HEADING to GraderList.KEY,
        ), o)
        // No graded model anywhere: one list A to Z, without headings but the key.
        assertEquals(listOf("v/Gemma", "v/qwen", MENU_HEADING), GraderList.options(emptyList(), "", listOf(row("qwen"), row("Gemma")), emptyMap(), "v/qwen").map { it.first })
    }

    @Test fun `the web-and-files set is ten of each`() {
        assertEquals(30, RouteCheck.SET.size)
        for (r in RouteCheck.ROUTES) assertEquals(10, RouteCheck.SET.count { it.want == r })
        assertEquals(30, RouteCheck.SET.map { it.text }.distinct().size)
        // A short follow-up goes with the message before it, as the chat sends it.
        assertEquals(3, RouteCheck.SET.count { "(A follow-up to the user's earlier message" in it.state })
        // The files ones are worded as in a project's chat; the model reads every message the same way (5.8.119).
        assertTrue(RouteCheck.SET.filter { it.want == RouteCheck.FILES }.all { it.project })
        assertTrue(RouteCheck.SET.all { it.state.startsWith(RouteCheck.STATE_PREFIX) })
        assertTrue(RouteCheck.SET.count { it.want == RouteCheck.NOTHING && it.project } == 5)
    }

    @Test fun `a search is left out only at a clear no`() {
        // "Shorter please": no search at all.
        val none = RouteCheck.route(mapOf("web" to 0.04, "files" to 0.06, "nothing" to 0.90))
        assertFalse(none.web); assertFalse(none.files)
        assertEquals("web 4%, files 6%, nothing 90%", none.said)
        // Needs both: both stay.
        val both = RouteCheck.route(mapOf("web" to 0.45, "files" to 0.50, "nothing" to 0.05))
        assertTrue(both.web); assertTrue(both.files)
        // Unsure: the web is offered (35%), the files are skipped (10%). Exactly 25% is still left out.
        val unsure = RouteCheck.route(mapOf("web" to 0.35, "files" to 0.10, "nothing" to 0.55))
        assertTrue(unsure.web); assertFalse(unsure.files)
        assertFalse(RouteCheck.route(mapOf("web" to 0.25, "files" to 0.26, "nothing" to 0.49)).web)
        // No answer: as without the check.
        assertTrue(RouteCheck.route(null).web && RouteCheck.route(null).files)
        // An answer with only a choice counts as sure of it.
        assertEquals(mapOf("web" to 0.0, "files" to 1.0, "nothing" to 0.0), RouteCheck.probs(org.json.JSONObject("""{"choice":"files"}""")))
        assertNull(RouteCheck.probs(org.json.JSONObject("""{"choice":"other"}""")))
    }

    @Test fun `twenty-seven right and at most one needed search left out`() {
        // Right: the first choice is the wanted one. Lost: the wanted search would be left out.
        assertEquals(true to false, RouteCheck.judge(mapOf("web" to 0.7, "files" to 0.1, "nothing" to 0.2), "web"))
        assertEquals(false to false, RouteCheck.judge(mapOf("web" to 0.5, "files" to 0.3, "nothing" to 0.2), "files"))
        assertEquals(false to true, RouteCheck.judge(mapOf("web" to 0.05, "files" to 0.2, "nothing" to 0.75), "files"))
        assertEquals(false to false, RouteCheck.judge(mapOf("web" to 0.6, "files" to 0.1, "nothing" to 0.3), "nothing"))
        assertEquals(false to false, RouteCheck.judge(null, "web"))
        assertTrue(RouteCheck.passed(27, 30, 1))
        assertFalse(RouteCheck.passed(26, 30, 0))
        assertFalse(RouteCheck.passed(29, 30, 2))
        // A result of the 18 messages of before (5.8.116 to 5.8.118) doesn't pass this set, however good.
        assertFalse(RouteCheck.passed(18, 18, 0))
        val r = DecisionRecord(1L, "v/d3", "d3", "classify", 16, 18, 0.1, 0, 7.0, routeRight = 28, routeAsked = 30, routeLost = 1)
        assertNull(RouteCheck.whyNot(r))
        assertTrue("web and files: 28 of 30 right, 1 needed left out (passed)" in r.line())
        assertTrue("has changed since d3 was asked" in RouteCheck.whyNot(r.copy(routeRight = 18, routeAsked = 18, routeLost = 0))!!)
        assertTrue("hasn't been asked" in RouteCheck.whyNot(r.copy(routeAsked = 0))!!)
        assertTrue("didn't pass" in RouteCheck.whyNot(r.copy(routeLost = 2))!!)
        assertEquals(r, DecisionRecord.from(r.json()))
        // The project-search result doesn't stand in for this one.
        assertTrue("hasn't been asked" in RouteCheck.whyNot(r.copy(routeAsked = 0, passAsked = 16, passRight = 16))!!)
    }
}
