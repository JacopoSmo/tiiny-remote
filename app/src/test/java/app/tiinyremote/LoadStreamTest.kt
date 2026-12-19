package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Tiiny's load stream (5.8.72). The ordinary events are the Tiiny's own, from the log of 19 Dec 2026 17:51 (cut there after 300 characters). */
class LoadStreamTest {
    private val init = """{"action": "launch", "model_id": "microsoft/TRELLIS.2-4B", "fullname": "microsoft/TRELLIS.2-4B", "status": "dispatching", "ts": 1797699081, "startup_session_id": "a2cc24e2ffac495a9aedaa00d0bc36af", "startup_stage": "", "startup_message": "", "startup_error": "", "container_id": "", "container_status": null}"""
    private val accepted = """{"action": "launch", "model_id": "microsoft/TRELLIS.2-4B", "fullname": "microsoft/TRELLIS.2-4B", "result": {"message": "start loading microsoft/TRELLIS.2-4B", "progress": 0}, "ts": 1797699081, "startup_session_id": "389f384349ce4cd29f8203e50778d950", "startup_stage": "docker_run", "startup_message": "Starting"}"""
    private val loading = """{"action": "launch", "model_id": "microsoft/TRELLIS.2-4B", "fullname": "microsoft/TRELLIS.2-4B", "status": "loading", "progress": 52.0, "stage": "", "downloaded_bytes": 0, "total_bytes": 0}"""
    private val running = """{"action": "launch", "model_id": "microsoft/TRELLIS.2-4B", "fullname": "microsoft/TRELLIS.2-4B", "status": "running", "progress": 100.0, "stage": ""}"""

    @Test fun theSixLoadsEventsAreOrdinary() {
        assertTrue(LoadStream.ordinary(LoadStream.event("init", init)))
        assertTrue(LoadStream.ordinary(LoadStream.event("progress", accepted)))
        assertTrue(LoadStream.ordinary(LoadStream.event("progress", loading)))
        assertTrue(LoadStream.ordinary(LoadStream.event("done", running)))
        assertEquals("dispatching", LoadStream.event("init", init).status)
        assertEquals("docker_run", LoadStream.event("progress", accepted).stage)
        assertEquals("", LoadStream.reasonOf(LoadStream.event("progress", accepted)))   // "Starting" is no reason
    }

    @Test fun anErrorAnUnknownEventOrAnUnknownStatusIsNotOrdinary() {
        val failed = LoadStream.event("progress", """{"status": "loading", "startup_error": "container exited with code 137", "startup_message": "Starting"}""")
        assertFalse(LoadStream.ordinary(failed))
        assertEquals("container exited with code 137", LoadStream.reasonOf(failed))
        val other = LoadStream.event("error", """{"message": "not enough NPU memory"}""")
        assertFalse(LoadStream.ordinary(other))
        assertEquals("not enough NPU memory", LoadStream.reasonOf(other))
        assertFalse(LoadStream.ordinary(LoadStream.event("progress", """{"status": "failed"}""")))
        assertTrue(LoadStream.ordinary(LoadStream.event("done", "not json at all")))   // a "done" the app can't read is still the end
    }

    @Test fun nullFieldsAreEmptyNotTheWordNull() {
        val e = LoadStream.event("progress", """{"status": "loading", "startup_error": null, "startup_message": null}""")
        assertEquals("", e.error)
        assertEquals("", e.message)
        assertTrue(LoadStream.ordinary(e))
    }

    @Test fun theDroppedLoadsMessageCarriesTheTiinysReason() {
        val plain = NpuRoom.dropped("d3-lite", 50.0, null, false)
        assertTrue(plain.startsWith("The Tiiny stopped loading d3-lite without giving a reason"))
        val said = NpuRoom.dropped("d3-lite", 50.0, null, false, "container exited with code 137")
        assertTrue(said.startsWith("The Tiiny stopped loading d3-lite: it accepted the load, then dropped the model. The Tiiny says: container exited with code 137"))
        assertEquals("The Tiiny stopped loading d3-lite. It says: x", NpuRoom.droppedShort("d3-lite", 50.0, null, "x"))
        assertTrue("The Tiiny says: x This has helped:" in NpuRoom.window("d3-lite", 98.0, null, null, false, "x"))
        assertTrue("The Tiiny gave no reason. This has helped:" in NpuRoom.window("d3-lite", 98.0, null, null, false))
    }

    @Test fun theLogKeepsAThousandEntries() = assertEquals(1000, LogKeep.KEEP)
}
