package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Tiiny's load stream (5.8.72, read by Tiiny's developer pages since 5.8.73).
 *
 * The first three events are the Tiiny's own, from the log of 19 Dec 2026 17:51 (cut there after 300 characters).
 * No refused, failed or pushed-out load has been seen yet, and the pages show no example of one: those events are
 * built from the field names the pages give (success, interrupted, reason, result.code, result.status,
 * startup_error, npu_required, npu_available, npu_total). Where exactly the Tiiny puts them shows in the first real
 * one, which the app logs in full.
 */
class LoadStreamTest {
    private val init = """{"action": "launch", "model_id": "microsoft/TRELLIS.2-4B", "fullname": "microsoft/TRELLIS.2-4B", "status": "dispatching", "ts": 1797699081, "startup_session_id": "a2cc24e2ffac495a9aedaa00d0bc36af", "startup_stage": "", "startup_message": "", "startup_error": "", "container_id": "", "container_status": null}"""
    private val accepted = """{"action": "launch", "model_id": "microsoft/TRELLIS.2-4B", "fullname": "microsoft/TRELLIS.2-4B", "result": {"message": "start loading microsoft/TRELLIS.2-4B", "progress": 0}, "ts": 1797699081, "startup_session_id": "389f384349ce4cd29f8203e50778d950", "startup_stage": "docker_run", "startup_message": "Starting"}"""
    private val running = """{"action": "launch", "model_id": "microsoft/TRELLIS.2-4B", "fullname": "microsoft/TRELLIS.2-4B", "status": "running", "progress": 100.0, "stage": ""}"""

    private fun opening(vararg events: Pair<String, String>): Pair<Boolean?, String> {
        val o = LoadStream.Opening()
        var began: Boolean? = null
        for ((name, data) in events) { began = o.take(LoadStream.event(name, data)); if (began != null) break }
        return began to o.why
    }

    @Test fun theRealLoadBeginsAtItsFirstProgressNotAtInit() {
        assertNull(opening("init" to init).first)
        assertEquals(true, opening("init" to init, "progress" to accepted).first)
        assertEquals("running", LoadStream.event("progress", running).status)
        assertNull(LoadStream.event("progress", running).success)   // no "success" outside "done"
    }

    @Test fun aRefusalIsErrorThenDoneWithSuccessFalse() {
        val (began, why) = opening(
            "init" to init,
            "error" to """{"result": {"code": "INSUFFICIENT_STORAGE", "status": 507, "npu_required": 56, "npu_available": 31, "npu_total": 100}}""",
            "done" to """{"success": false}""")
        assertEquals(false, began)
        assertEquals("not enough NPU memory, even after unloading other models (the Tiiny's figures: needed 56, available 31, total 100)", why)
        assertEquals("the model is not downloaded", opening("error" to """{"result": {"status": 400}}""", "done" to """{"success": false}""").second)
        assertEquals("the model is not on the Tiiny", opening("error" to """{"result": {"status": 404, "code": "x"}}""", "done" to """{"success": false}""").second)
        // The error alone decides nothing: "done" does.
        assertNull(opening("init" to init, "error" to """{"result": {"status": 507}}""").first)
    }

    @Test fun theReasonIsReadWhereverTheTiinyPutsIt() {
        fun words(data: String) = LoadStream.errorWords(LoadStream.event("error", data))
        assertEquals("the model is being deleted, an earlier cleanup failed, or the load was cancelled", words("""{"status": 409}"""))
        assertEquals("not enough NPU memory, even after unloading other models", words("""{"result": {"error": {"code": "INSUFFICIENT_STORAGE", "message": "x"}}}"""))
        assertEquals("the model went away", words("""{"result": {"status": 418, "message": "the model went away"}}"""))
        assertEquals("the Tiiny gave no reason", words("{}"))
        assertEquals("the Tiiny gave no reason", words("not json"))
    }

    @Test fun aStartThatFailsSaysTheStartupErrorOfTheErrorEventOnly() {
        assertEquals("it failed to start: container exited with code 137",
            LoadStream.errorWords(LoadStream.event("error", """{"startup_error": "container exited with code 137", "result": {"status": 409}}""")))
        // The Tiiny's own, 19 Dec 2026 21:05:12 (d3-lite at 96% registered, 6.4 GB free): said in one line.
        val real = """{"status": "loading", "error": "", "startup_stage": "cancelled", "startup_error": "Container exited before readiness: status=missing, error=Error: No such object: 4fa6b92ba9632cf0dcd1082d602277a62c48019e79e9677cea0f5312958caeb5; container log: [2026-12-19 20:05:10.308] [tid 10] [error] src/tcim_module_impl.cc:482:LoadModel: 'Init(option) ' values: 1 !=0 FAILED! | [2026-12-19 20:05:10.308] [tid 10] [error] Failed to load model from memory, status: 1 | Assertion failed: [REDACTED_ERROR_DETAIL]", "success": false, "toast": {"message": "Model loading failed. Please unload all models and reload."}}"""
        val words = LoadStream.errorWords(LoadStream.event("error", real))
        assertEquals("it failed to start: the Tiiny couldn't load it into NPU memory (\"Failed to load model from memory\")", words)
        assertEquals(false, LoadStream.event("done", real).success)
        assertEquals("it failed to start: Container exited before readiness: status=missing, error=Error: No such object: abc", LoadStream.startupWords("Container exited before readiness: status=missing, error=Error: No such object: abc; container log: x"))

        // A startup_error on another event can be from an earlier attempt: it decides nothing.
        assertEquals(true, opening("progress" to """{"status": "loading", "startup_error": "container exited with code 137"}""").first)
    }

    @Test fun aPushedOutLoadHasNoErrorEvent() {
        val (began, why) = opening("done" to """{"success": false, "interrupted": true, "reason": "scheduler_eviction"}""")
        assertEquals(false, began)
        assertTrue(why, why.startsWith("another load pushed it out"))
        assertEquals("it was unloaded while it was loading", LoadStream.interruptedWords("explicit_unload"))
        assertEquals("its start was interrupted", LoadStream.interruptedWords("startup_interrupted"))
        assertEquals("the load was interrupted (something_new)", LoadStream.interruptedWords("something_new"))
        assertEquals("the load was interrupted", LoadStream.interruptedWords(""))
    }

    @Test fun successIsReadFromDone() {
        assertEquals(true, LoadStream.event("done", """{"success": true}""").success)
        assertEquals(false, LoadStream.event("done", """{"success": false}""").success)
        assertNull(LoadStream.event("done", """{"success": null}""").success)
        assertNull(LoadStream.event("done", "not json").success)
        assertEquals(true, opening("done" to """{"success": true}""").first)
    }

    @Test fun theDroppedLoadsMessageCarriesTheReason() {
        val plain = NpuRoom.dropped("d3-lite", 50.0, null, false)
        assertTrue(plain.startsWith("The Tiiny stopped loading d3-lite without giving a reason"))
        // On a nearly full NPU the message also says how the Tiiny makes room (NpuRoomTest has that case).
        // 5.8.74: a failed start (or no reason) isn't explained as a load pushed out; a pushed-out load is.
        assertTrue("needs more free memory to start than its share says" in NpuRoom.dropped("d3-lite", 99.0, null, false))
        assertTrue("needs more free memory to start" in NpuRoom.dropped("d3-lite", 99.0, null, false, "it failed to start: x"))
        assertTrue("one that is still loading goes first" in NpuRoom.dropped("d3-lite", 99.0, null, false, LoadStream.interruptedWords("scheduler_eviction")))
        assertTrue("goes first" !in NpuRoom.dropped("d3-lite", 99.0, null, false, "it failed to start: x"))
        val said = NpuRoom.dropped("d3-lite", 50.0, null, false, "another load pushed it out")
        assertTrue(said, said.startsWith("The Tiiny stopped loading d3-lite: it accepted the load, then dropped the model. Why: another load pushed it out."))
        assertEquals("The Tiiny stopped loading d3-lite: x.", NpuRoom.droppedShort("d3-lite", 50.0, null, "x"))
        assertTrue("Why: x. This has helped:" in NpuRoom.window("d3-lite", 98.0, null, null, false, "x"))
        assertTrue("The Tiiny gave no reason. This has helped:" in NpuRoom.window("d3-lite", 98.0, null, null, false))
    }

    // 5.8.98: 3,000 kept (in memory and across a restart), 1,500 shown and shared at once.
    @Test fun theLogKeepsThreeThousandEntries() {
        assertEquals(3000, LogKeep.KEEP)
        assertEquals(LogKeep.KEEP, ApiLog.MAX)
        assertEquals(1500, ApiLog.SHOWN)
    }
}
