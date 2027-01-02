package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.143: the look at what the TiinyOS update by three buttons needs; only read, only shapes in the log. */
class OsUpdateLookTest {
    @Test fun `the two questions are asked once a version and are no part of the older list`() {
        assertEquals(listOf("/upgrade/api/v2/device", "/upgrade/api/v2/jobs/current"), AskedOnce.UPDATE_STEPS.map { it.second })
        assertTrue(AskedOnce.ALL.containsAll(AskedOnce.UPDATE_STEPS.map { it.first }))
        // A Tiiny asked in 5.8.105 has the old three as answered, not these.
        val done = AskedOnce.done("0.1.64", "0.1.64", "")
        for ((name, _) in AskedOnce.UPDATE_STEPS) assertFalse(name, name in done)
        // Once answered for a version, not again; a new version asks anew.
        val kept = """{"os":"0.1.64","done":["${AskedOnce.UPDATE_STEPS[0].first}"]}"""
        assertTrue(AskedOnce.UPDATE_STEPS[0].first in AskedOnce.done("0.1.64", "", kept))
        assertFalse(AskedOnce.UPDATE_STEPS[0].first in AskedOnce.done("0.1.65", "", kept))
    }

    @Test fun `the answer's shape shows states and actions and no serial number`() {
        val device = JSONObject("""{"data":{"sn":"TP123456789","device_id":4711,"versions":{"current":"0.1.64","os":"0.1.64"},
            "execution_gate":{"status":"open","reason":"The device is free to update now."},"admission":{"status":"ready"},
            "allowed_actions":["download","install","reboot"],"pending_activation":null,"reboot_pending":false,
            "activity":{"status":"idle"},"owner_name":"Jakub"}}""")
        val said = AskedOnce.shape(device)
        assertTrue(said, "allowed_actions: [\"download\", \"install\", \"reboot\"]" in said)
        assertTrue(said, "status: \"ready\"" in said)
        assertTrue(said, "status: \"idle\"" in said)
        assertTrue(said, "reboot_pending: false" in said)
        assertTrue(said, "current: \"0.1.64\"" in said)
        // What names the device or a person, and free text, stay out.
        assertFalse(said, "TP123456789" in said)
        assertFalse(said, "4711" in said)
        assertFalse(said, "Jakub" in said)
        assertFalse(said, "free to update" in said)
        assertTrue(said, "sn: text" in said)
        assertTrue(said, "device_id: number" in said)
    }

    @Test fun `a list is shown whole only when every entry is a short plain word`() {
        assertEquals("{allowed_actions: [text ×2]}", AskedOnce.shape(JSONObject("""{"allowed_actions":["download","call 192.168.1.5 now"]}""")))
        assertEquals("{names: [text ×2]}", AskedOnce.shape(JSONObject("""{"names":["download","install"]}""")))
        assertEquals("{target_versions: [\"0.1.65\", \"0.1.66\"]}", AskedOnce.shape(JSONObject("""{"target_versions":["0.1.65","0.1.66"]}""")))
    }

    @Test fun `a running job's step and progress are shown, its texts are not`() {
        val job = JSONObject("""{"data":{"id":"job-7f3a","type":"download","state":"RUNNING","target_version":"0.1.65",
            "execution":{"phase":"downloading"},"progress":{"percent":41.5,"stage_progress_known":true,"metric":{"current_item":"image layer sha256:abc"}},
            "error":{"message":"none so far"}}}""")
        val said = AskedOnce.shape(job)
        assertTrue(said, "phase: \"downloading\"" in said)
        assertTrue(said, "state: \"RUNNING\"" in said)
        assertTrue(said, "type: \"download\"" in said)
        assertTrue(said, "target_version: \"0.1.65\"" in said)
        assertTrue(said, "percent: 41.5" in said)
        assertFalse(said, "job-7f3a" in said)
        assertFalse(said, "sha256" in said)
        assertFalse(said, "none so far" in said)
    }
}
