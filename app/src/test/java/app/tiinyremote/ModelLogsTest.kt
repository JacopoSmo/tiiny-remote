package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/**
 * The Tiiny's model logs (5.8.73). The session and the two lines are the examples of Tiiny's developer pages
 * (dev.tiiny.ai, Model logs, read 19 Dec 2026), shortened to the fields the app reads. None has been read from a
 * Tiiny yet.
 */
class ModelLogsTest {
    private val zurich = ZoneId.of("Europe/Zurich")
    private val session = JSONObject("""{"session_id": "52083e91cde149eea3d255a10146d42c", "model_id": "baidu/Unlimited-SVG", "status": "stopped",
        "created_at": "2026-12-14T09:43:21.330043+00:00", "ended_at": "2026-12-14T09:53:49.541071+00:00", "stop_reason": "explicit_stop", "session_type": "model"}""")

    @Test fun aSessionInALine() {
        assertEquals("Unlimited-SVG: started 14 Dec 10:43:21, ended 14 Dec 10:53:49 (status stopped; stopped on request)", ModelLogs.sessionLine(session, zurich))
        val running = JSONObject(session.toString()).put("status", "running").put("ended_at", JSONObject.NULL).put("stop_reason", JSONObject.NULL)
        assertEquals("Unlimited-SVG: started 14 Dec 10:43:21, still running (status running)", ModelLogs.sessionLine(running, zurich))
    }

    @Test fun onlyAFailedStartOrAPushedOutLoadIsUnusual() {
        assertFalse(ModelLogs.unusual(session))
        assertFalse(ModelLogs.unusual(JSONObject(session.toString()).put("stop_reason", "explicit_unload")))
        assertTrue(ModelLogs.unusual(JSONObject(session.toString()).put("stop_reason", "scheduler_eviction")))
        assertTrue(ModelLogs.unusual(JSONObject(session.toString()).put("stop_reason", "startup_failed")))
        assertTrue(ModelLogs.unusual(JSONObject(session.toString()).put("status", "failed").put("stop_reason", JSONObject.NULL)))
    }

    @Test fun stopReasonsInPlainWords() {
        assertEquals("pushed out to make room for another load", ModelLogs.stopWords("scheduler_eviction"))
        assertEquals("failed to start", ModelLogs.stopWords("startup_failed"))
        assertEquals("something_new", ModelLogs.stopWords("something_new"))
    }

    @Test fun aLogLineShort() {
        val line = JSONObject("""{"id": 188997, "ts": "2026-12-14T09:53:49.451548+00:00", "source": "manager", "level": "info", "event": "model.stop.completed",
            "trace_id": null, "message": "Model stop completed", "details": {"stop_reason": "explicit_stop"}}""")
        assertEquals("10:53:49 manager/info model.stop.completed: Model stop completed {\"stop_reason\":\"explicit_stop\"}", ModelLogs.entryLine(line, zurich))
        val bare = JSONObject("""{"ts": "2026-12-14T09:43:21.352180+00:00", "source": "container", "level": "error", "event": null, "message": "out of memory"}""")
        assertEquals("10:43:21 container/error: out of memory", ModelLogs.entryLine(bare, zurich))
    }

    /** 19 Dec 2026 21:04:42: the second try was running when the app looked; it was written and taken for said. */
    @Test fun onlyAnEndedFailedSessionIsWrittenAndEachOnce() {
        val failed = JSONObject(session.toString()).put("session_id", "first").put("status", "failed").put("stop_reason", "startup_failed")
        val running = JSONObject(session.toString()).put("session_id", "second").put("status", "active").put("ended_at", JSONObject.NULL).put("stop_reason", JSONObject.NULL)
        assertEquals(listOf("first"), ModelLogs.toSay(listOf(running, failed, session)) { true }.map { it.getString("session_id") })
        assertTrue(ModelLogs.toSay(listOf(running, failed)) { it != "first" }.isEmpty())
    }

    @Test fun aFullPageIsNotCalledAll() {
        assertEquals("the newest 200 model sessions looked at", ModelLogs.shown(200))
        assertEquals("37 model session(s)", ModelLogs.shown(37))
    }

    @Test fun aSwitchedOffControlsColourIsRecognised() {
        assertTrue(offAlpha(0.38f))
        assertFalse(offAlpha(1f))
        assertFalse(offAlpha(0.6f))
    }

    @Test fun aTimeThatCannotBeReadStaysAsItCame() = assertEquals("soon", ModelLogs.time("soon", zurich))
}
