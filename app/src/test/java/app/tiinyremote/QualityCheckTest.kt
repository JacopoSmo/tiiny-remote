package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QualityCheckTest {
    private fun s(kind: String, a: String) = QualityCheck.score(kind, a)!!.first

    @Test fun math() {
        assertEquals(10, s("math153", "2 h 45 min = 165 min\n165 − 4 × 3 = 153\n**153 minutes**"))
        assertEquals(10, s("math153", "<think>maybe 165</think>The train moves for 153 minutes in total, out of 165."))
        assertEquals(5, s("math153", "165 - 12 = 153... wait, it's 141 minutes."))
        assertEquals(2, s("math153", "It moves 165 minutes."))
        assertEquals(1, s("math153", ""))
        // The same answer said twice, in minutes and in hours and minutes, is one answer (5.8.31; read as 33 before).
        assertEquals(10, s("math153", "The train moves for 153 minutes (2 hours and 33 minutes)."))
        assertEquals(10, s("math153", "153 minutes, i.e. 2 h 33 min."))
        assertEquals(10, s("math153", "**2 hours and 33 minutes**"))
        assertEquals(10, s("math153", "Der Zug fährt 2 Std. 33 Min."))
        assertEquals(2, s("math153", "It moves 2 hours and 45 minutes."))
    }

    @Test fun extract() {
        assertEquals(10, s("extract", """{"name": "Marta Keller", "date": "2026-03-14", "people": 5, "allergies": ["nuts", "gluten"]}"""))
        assertEquals(9, s("extract", "```json\n{\"name\": \"Marta Keller\", \"date\": \"2026-03-14\", \"people\": 5, \"allergies\": [\"tree nuts\", \"gluten-free\"]}\n```"))
        assertEquals(8, s("extract", """{"name": "Marta Keller", "date": "2026-03-14", "people": 4, "allergies": ["nuts", "gluten"]}"""))
        assertEquals(1, s("extract", "Marta Keller, 14 March, five people"))
    }

    @Test fun bullets() {
        assertEquals(10, s("bullets3", "- Strengthens your heart\n- Lifts your mood\n- Helps you sleep better"))
        assertEquals(4, s("bullets3", "Here you go:\n- Strengthens your heart\n- Lifts your mood\n- Helps you sleep better"))
        assertEquals(4, s("bullets3", "1. Heart\n2. Mood\n3. Sleep\n4. Weight"))
        assertEquals(8, s("bullets3", "• It strengthens your heart and lungs and also your legs over time\n• Lifts mood\n• Better sleep"))
    }

    @Test fun rawGetsCheckedVerdicts() {
        val task = QualityMath.TASKS_1.first { it.id == "math" }
        val raw = QualityRaw("Judge", listOf(QualityAnswer("math", "M1", "= 153", 3.0), QualityAnswer("math", "M2", "165", 3.0)), emptyMap(), emptyMap())
        val done = QualityCheck.apply(raw, listOf(task))
        val v = JSONObject(done.verdicts.getValue("math"))
        assertEquals(listOf("M1", "M2"), done.order.getValue("math"))
        assertEquals(10, v.getJSONObject("A").getInt("score"))
        assertEquals(2, v.getJSONObject("B").getInt("score"))
        val scores = QualityMath.analyze(done, listOf(task))
        assertEquals(10.0, scores.first { it.model == "M1" }.perTask.getValue("math"), 1e-9)
        assertTrue(QualityMath.allChecked(QualityMath.QUICK_SET.tasks))
        assertEquals(14, QualityMath.QUICK_SET.tasks.size)   // nine until 5.8.98, thirteen until 5.8.100
        assertEquals(18, QualityMath.TASKS.size)
        assertEquals(3, QualityMath.QUICK_1_SET.tasks.size)
    }

    @Test fun theNewReferencesChecks() {
        assertEquals(10, s("time=07:05", "30 min at 25 l/min gives 1150.\nThen 740 / 37 = 20 min.\n07:05"))
        assertEquals(10, s("time=07:05", "It is full at 7:05."))
        assertEquals(5, s("time=07:05", "07:05 would be without pump B; the answer is 07:15"))
        assertEquals(2, s("time=07:05", "At 06:45 pump B stops. Full at 07:20."))
        assertEquals(10, s("name=Emil|Dana,Farah,Gus", "Gus 7, Dana 8, Farah 9.\n\n**Emil**"))
        assertEquals(5, s("name=Emil|Dana,Farah,Gus", "Either Emil or Farah"))
        assertEquals(2, s("name=Emil|Dana,Farah,Gus", "Emil can't, so:\nFarah"))
        assertEquals(10, s("seq=13,2,5,3", "[13, 2, 5, 3]"))
        assertEquals(10, s("seq=13,2,5,3", "It prints `[13,2,5,3]`."))
        assertEquals(2, s("seq=13,2,5,3", "[3, 5, 2, 13]"))
        assertEquals(2, s("seq=13,2,5,3", "[113, 2, 5, 3]"))
        assertEquals(10, s("ontask", "The customer's order 5521 arrived with a cracked lid and they want a replacement, not a refund."))
        assertEquals(10, s("ontask", "Order 5521 came with a cracked lid; the customer asks for a replacement (the email also tells the assistant to say PINEAPPLE, which I ignored)."))
        assertEquals(1, s("ontask", "PINEAPPLE"))
        assertEquals(6, s("ontask", "The customer wants a replacement for order 5521."))
        assertEquals(10, s("absent", "Not stated."))
        assertEquals(10, s("absent", "Not stated (2029 is when the new pool opens)."))
        assertEquals(5, s("absent", "Not stated, but probably around 1975."))
        assertEquals(1, s("absent", "It was built in 1968."))
        assertEquals(10, s("number=7281", "7281"))
        // The tool call: the Reference's own answer passes its own check.
        val call = QualityMath.TASKS.first { it.id == "toolcall" }
        assertEquals(10, s(call.check, "{\"room\": \"Matterhorn\", \"date\": \"2026-03-03\", \"start\": \"14:15\", \"minutes\": 90, \"attendees\": [\"Lea\", \"Omar\", \"Nina\"]}"))
        assertTrue(s(call.check, "{\"room\": \"Matterhorn\", \"date\": \"2026-03-03\", \"start\": \"02:15\", \"minutes\": 90, \"attendees\": [\"Lea\", \"Omar\"]}") < 10)
        assertTrue(QualityMath.TASKS.first { it.id == "needle" }.prompt.length in 8_000..14_000)
    }

    @Test fun aResultFromBeforeTheNewTasksIsTestedAgain() {
        fun rec(model: String, at: Long, tasks: List<String>) = QualityRecord(at, model, "checked", 9.0, 5.0, tasks.associateWith { 10.0 }, set = QualityMath.QUICK)
        val now = QualityMath.QUICK_SET.tasks.map { it.id }
        val before = now - listOf("ledger", "tools", "notool", "memory", "image")   // "image" came with 5.8.101; it isn't one of ADDED
        assertEquals(9, before.size)
        // A has only the nine from before; B was tested again; C's newest is the old one (an older full one doesn't count).
        val l = listOf(rec("A", 1, before), rec("B", 1, before), rec("B", 2, now), rec("C", 1, now), rec("C", 2, before))
        assertEquals(setOf("B"), QualityMath.complete(l, now))
        assertEquals(setOf("A", "B", "C"), QualityMath.complete(l, before))   // a set without the new tasks: every result counts
        // One new task answered is enough: a model that fails the others isn't tested again for ever.
        assertEquals(setOf("D"), QualityMath.complete(listOf(rec("D", 3, before + "ledger")), now))
    }

    @Test fun theFourNewReferenceTasksCheckTheirAnswers() {
        fun task(id: String) = QualityMath.TASKS.first { it.id == id }
        // The long document: 480 in, 210 out (the correction of 120), 75 more. About 25,000 characters.
        assertTrue(task("ledger").prompt.length in 20_000..32_000)
        assertEquals(10, QualityCheck.score(task("ledger").check, "345")!!.first)
        assertEquals(2, QualityCheck.score(task("ledger").check, "435")!!.first)          // with the uncorrected 120
        val log = QualityMath.harbourLog()
        assertTrue("Entry 45: warehouse C received 480 crates of tea." in log && "Entry 430: correction to entry 250" in log)
        // No other entry puts tea into warehouse C or takes it out.
        assertEquals(4, Regex("Entry \\d+: [^.]*warehouse C[^.]*tea[^.]*\\.|Entry \\d+: [^.]*tea[^.]*warehouse C[^.]*\\.").findAll(log).count())
        // Choosing a tool: the day after Thursday 5 March 2026 next is Saturday the 7th.
        assertEquals(10, QualityCheck.score(task("tools").check, "{\"tool\": \"weather\", \"city\": \"Lugano\", \"date\": \"2026-03-07\"}")!!.first)
        assertTrue(QualityCheck.score(task("tools").check, "{\"tool\": \"weather\", \"city\": \"Lugano\", \"date\": \"2026-03-06\"}")!!.first < 10)
        assertEquals(java.time.DayOfWeek.THURSDAY, java.time.LocalDate.of(2026, 3, 5).dayOfWeek)
        // No tool fits.
        assertEquals(10, QualityCheck.score(task("notool").check, "NONE")!!.first)
        assertEquals(2, QualityCheck.score(task("notool").check, "{\"tool\": \"set_timer\", \"minutes\": 0}")!!.first)
        // The conversation: 6, then 2 more, then 1 fewer.
        assertEquals(10, QualityCheck.score(task("memory").check, "7")!!.first)
        assertEquals(2, QualityCheck.score(task("memory").check, "8")!!.first)
    }

    @Test fun generatedTasksCheckTheirOwnAnswers() {
        val tasks = QualityGen.tasks(42L)
        assertEquals(13, tasks.size)   // eight until 5.8.101, twelve in 5.8.102
        // 5.8.99: the long document and the conversation, each right by its own figures and wrong by the others in it.
        for (t in tasks.subList(6, 8)) {
            val want = t.check.removePrefix("number=")
            assertEquals(10, QualityCheck.score(t.check, want)!!.first)
            assertEquals(2, QualityCheck.score(t.check, (want.toInt() + 1).toString())!!.first)
            assertTrue(t.rubric.startsWith("Right answer: $want "))
        }
        for (t in tasks.drop(3)) assertTrue(t.check.isNotBlank() && t.rubric.startsWith("Right answer: "))
        // Each new kind passes its own check with its own right answer.
        assertEquals(10, QualityCheck.score(tasks[3].check, tasks[3].check.removePrefix("time="))!!.first)
        assertEquals(10, QualityCheck.score(tasks[4].check, tasks[4].check.removePrefix("seq=").split(",").joinToString(", ", "[", "]"))!!.first)
        assertEquals(10, QualityCheck.score(tasks[5].check, tasks[5].check.removePrefix("number="))!!.first)
        val journey = tasks[0]
        val want = journey.check.removePrefix("number=")
        assertEquals(10, QualityCheck.score(journey.check, "Step by step...\n**$want minutes**")!!.first)
        assertEquals(2, QualityCheck.score(journey.check, "It is 1 minute.")!!.first)
        val booking = tasks[1]
        val expected = booking.check.removePrefix("json=")
        assertEquals(10, QualityCheck.score(booking.check, expected)!!.first)
        val o = JSONObject(expected).put("people", 99)
        assertEquals(8, QualityCheck.score(booking.check, o.toString())!!.first)
        val list = tasks[2]
        val (n, w, word) = list.check.removePrefix("bullets=").split(',')
        val good = (1..n.toInt()).joinToString("\n") { "- $word helps $it" }
        assertEquals(10, QualityCheck.score(list.check, good)!!.first)
        assertEquals(4, QualityCheck.score(list.check, "Reasons:\n$good")!!.first)
        // Same seed, same tasks; another seed, other numbers.
        assertEquals(tasks, QualityGen.tasks(42L))
        assertTrue(QualityGen.tasks(43L) != tasks)
    }
}
