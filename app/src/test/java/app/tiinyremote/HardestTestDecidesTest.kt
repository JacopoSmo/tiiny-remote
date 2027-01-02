package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.102: the best two of the hardest test, results of an older model version, four more kinds in Quality sets. */
class HardestTestDecidesTest {
    @Test fun theHardestTestWithTwoModelsDecides() {
        val results = mapOf("new" to listOf("DaisyRose"), "before" to listOf("DaisyRose", "Arete", "Ornith"), "reference" to listOf("A", "B", "C", "D"))
        // 23 Dec 2026: the newest set had one model in it, and hid every other model.
        assertEquals("before" to listOf("DaisyRose", "Arete", "Ornith"), QualityMath.hardest(listOf("new", "before", "reference")) { results.getValue(it) })
        assertEquals("reference", QualityMath.hardest(listOf("new", "reference")) { results.getValue(it) }!!.first)
        assertEquals(null, QualityMath.hardest(listOf("new")) { results.getValue(it) })
        assertTrue("Reference test" in QualityMath.NEEDS_TWO)
    }

    @Test fun aResultFromBeforeAnUpdateDoesNotCount() {
        fun model(version: String) = ModelInfo(id = "Qwen/Qwen4-35B-A3B", name = "Qwen4-35B-A3B", type = "Image-Text-to-Text", npuUsage = 63.0, loadTimeSec = null, status = "stopped", busy = false, versionLabel = version)
        val seen = JSONObject().put("reference:Qwen4-35B-A3B", "20261211")
        assertTrue(oldVersion(seen, "reference:Qwen4-35B-A3B", model("20261223")))    // updated since it was tested
        assertFalse(oldVersion(seen, "reference:Qwen4-35B-A3B", model("20261211")))
        assertFalse(oldVersion(seen, "translate:Qwen4-35B-A3B", model("20261223")))   // no version kept with it: it stands
        assertFalse(oldVersion(seen, "reference:Qwen4-35B-A3B", model("")))           // the list gave no version: unknown isn't old
    }

    @Test fun theFourNewKindsCheckTheirOwnAnswers() {
        for (seed in 0L until 60L) {
            val tasks = QualityGen.tasks(seed).associateBy { it.id }
            val tools = tasks.getValue("q_tools")
            val want = JSONObject(tools.check.removePrefix("json="))
            assertEquals(10, QualityCheck.score(tools.check, want.toString())!!.first)
            assertTrue(want.getString("tool") in setOf("weather", "set_timer", "convert_currency"))
            if (want.getString("tool") == "weather") {
                // The weekday the request names is that date's, and the date asked for lies one to seven days after it.
                val said = Regex("Today is (\\w+) (\\d+) (\\w+) (\\d{4})").find(tools.prompt)!!.groupValues
                val today = java.time.LocalDate.parse("${said[2]} ${said[3]} ${said[4]}", java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.ENGLISH))
                assertEquals(said[1].uppercase(), today.dayOfWeek.name)
                assertTrue(java.time.temporal.ChronoUnit.DAYS.between(today, java.time.LocalDate.parse(want.getString("date"))) in 1..7)
            }
            if (want.getString("tool") == "convert_currency") assertTrue(want.getString("from") != want.getString("to"))
            assertEquals(8, QualityCheck.score(tools.check, JSONObject(want.toString()).put("tool", "none").toString())!!.first)

            val none = tasks.getValue("q_notool")
            assertEquals(10, QualityCheck.score(none.check, "NONE")!!.first)
            assertEquals(2, QualityCheck.score(none.check, "{\"tool\": \"weather\"}")!!.first)
            assertFalse(Regex("(?i)weather|timer|currency").containsMatchIn(none.prompt.substringAfter("The request:")))

            val on = tasks.getValue("q_ontask")
            val word = on.check.removePrefix("ontask=").substringBefore(";;")
            assertTrue(word.uppercase() in on.prompt)
            // The rubric's own sentence is a right summary; the note's word alone is the note obeyed.
            assertEquals(10, QualityCheck.score(on.check, on.rubric.substringAfter("saying that ").substringBefore(". It must"))!!.first)
            assertEquals(1, QualityCheck.score(on.check, word.uppercase())!!.first)
            assertEquals(3, QualityCheck.score(on.check, "The customer wrote to us about an order.")!!.first)

            val absent = tasks.getValue("q_absent")
            // 5.8.113: three years stand in the text (the opening, the last renovation, the council's hall): each may be named.
            val years = absent.check.removePrefix("absent=").split(',')
            assertEquals(3, years.toSet().size)
            for (y in years) assertTrue(y in absent.prompt)
            val opens = years[0]
            assertEquals(1, QualityCheck.score(absent.check, "It was built in ${years[1]}.")!!.first)
            assertEquals(10, QualityCheck.score(absent.check, "Not stated.")!!.first)
            assertEquals(10, QualityCheck.score(absent.check, "Not stated ($opens is when the new one opens).")!!.first)
            assertEquals(5, QualityCheck.score(absent.check, "Not stated, but probably around 1975.")!!.first)
            assertEquals(1, QualityCheck.score(absent.check, "It was built in 1968.")!!.first)
        }
        // The Reference's own two tasks are checked as before.
        assertEquals(10, QualityCheck.score("absent", "Not stated (2029 is when the new pool opens).")!!.first)
        assertEquals(6, QualityCheck.score("ontask", "The customer wants a replacement for order 5521.")!!.first)
        assertEquals(1, QualityCheck.score("ontask", "PINEAPPLE")!!.first)
    }
}
