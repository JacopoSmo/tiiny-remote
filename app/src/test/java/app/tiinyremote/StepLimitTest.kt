package app.tiinyremote

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.146: the step limit with tools kept (issue #12), the files note, the check of the tasks before. */
class StepLimitTest {
    @Test fun `the file steps of an earlier turn go into the next message as an app note`() {
        val before = listOf(
            CodeMsg("user", "Make a page"),
            CodeMsg("assistant", "Done: a page.", steps = listOf("wrote index.html", "wrote style.css")),
            CodeMsg("user", "Add a title"),
            CodeMsg("assistant", "Added.", steps = listOf("edited index.html")),
        )
        val (sent, note) = StepLimit.history(before)
        assertEquals(listOf("user", "assistant", "user", "assistant"), sent.map { it.first })
        // The model's own answers go back as it wrote them: nothing appended.
        assertEquals("Done: a page.", sent[1].second)
        assertEquals("Added.", sent[3].second)
        assertFalse(sent.any { it.first == "assistant" && "file steps" in it.second })
        assertEquals("(App note, not written by the user: in the turn before, these file steps were carried out: wrote index.html; wrote style.css)\n\nAdd a title", sent[2].second)
        // The last answer's steps wait for the message that is being sent now.
        assertEquals("(App note, not written by the user: in the turn before, these file steps were carried out: edited index.html)\n\n", note)
    }

    @Test fun `no steps mean no note and blank messages are left out`() {
        val (sent, note) = StepLimit.history(listOf(CodeMsg("user", "Hello"), CodeMsg("assistant", ""), CodeMsg("assistant", "Hi.")))
        assertEquals(listOf("user" to "Hello", "assistant" to "Hi."), sent)
        assertEquals("", note)
        assertEquals("", StepLimit.note(emptyList()))
    }

    @Test fun `the step limit is said under the answer and in the log`() {
        assertEquals("Stopped after 30 steps with tools: the work isn't finished. Send \"go on\" to continue.", StepLimit.said(30))
        assertEquals("the step limit (8) was reached and the model still asked for list_files, read_file: not carried out, said under the answer",
            StepLimit.logged(8, listOf("read_file", "list_files", "read_file")))
        assertTrue(StepLimit.LAST_CODE.startsWith("(App note: this is the last step"))
        assertTrue(StepLimit.LAST_CHAT.startsWith("(App note: this is the last step"))
    }

    private fun task(id: String) = QualityTask(id, id.replaceFirstChar { it.uppercase() }, "The prompt of $id, long enough.", "The rubric of $id.", 1500)

    @Test fun `the checker gets the tasks before after the reply of the writer`() {
        assertEquals(QualityMath.CHECK_HEAD + "[new]", QualityMath.checkPrompt(" [new] "))
        assertEquals("", QualityMath.checkTail(emptyList()))
        val p = QualityMath.checkPrompt("[new]", listOf(task("reason"), task("summary")))
        assertTrue(p.startsWith(QualityMath.CHECK_HEAD + "[new]\n\nThe tasks in use before, as a second JSON list."))
        val list = JSONArray(p.substring(p.lastIndexOf("\n[") + 1))
        assertEquals(2, list.length())
        assertEquals("old_reason", list.getJSONObject(0).getString("id"))
        assertEquals("The rubric of summary.", list.getJSONObject(1).getString("rubric"))
    }

    @Test fun `verdicts on the tasks before are read with their whole id`() {
        val long = "a".repeat(20)
        val v = QualityMath.parseCheck("""[{"id": "reason", "ok": false, "why": "two answers"}, {"id": "old_reason", "ok": false, "why": "15 answers"}, {"id": "old_$long", "ok": true}]""")
        assertEquals(false to "15 answers", v["old_reason"])
        assertEquals(true to "", v["old_$long"])
    }

    @Test fun `a faulty new task gives way to the one before unless that has a fault too`() {
        val verdicts = mapOf("old_reason" to (false to "15 answers"), "old_summary" to (true to "fine"))
        val (stays, gone) = QualityMath.afterFault(setOf("reason", "summary", "code", "poem"), setOf("reason", "summary", "code"), verdicts)
        // summary: the one before is fine. code: nothing said of the one before (an agent before 2.9.55), so it stays as it did.
        assertEquals(listOf("summary", "code"), stays)
        assertEquals(mapOf("reason" to "15 answers", "poem" to ""), gone)
        assertEquals(" Arete found a fault in summary, code, reason, poem: the task before stays for summary, code; " +
            "the set goes without reason, since the task before has a fault too; poem left out.", QualityMath.faultSaid("Arete", stays, gone))
        assertEquals("", QualityMath.faultSaid("Arete", emptyList(), emptyMap()))
        assertEquals(" Arete found a fault in german: the task before stays for german.", QualityMath.faultSaid("Arete", listOf("german"), emptyMap()))
    }

    @Test fun `the NAS job carries the tasks before as the tail of the check`() {
        val m = ModelInfo("Q/W", "W", "llm", null, null, "stopped", false)
        val spec = NightShift.freshSpec(m, "write", m, listOf(task("reason")))
        assertEquals(QualityMath.checkTail(listOf(task("reason"))), spec.getJSONObject("check").getString("tail"))
        assertEquals("", NightShift.freshSpec(m, "write", m).getJSONObject("check").getString("tail"))
        // Twice the tasks to work through: twice the room, so the check isn't cut off.
        assertEquals(24000, spec.getJSONObject("check").getInt("max_tokens"))
        assertEquals(12000, NightShift.freshSpec(m, "write", m).getJSONObject("check").getInt("max_tokens"))
        assertEquals("2.10.4", NasAgent.NEWEST)
    }
}
