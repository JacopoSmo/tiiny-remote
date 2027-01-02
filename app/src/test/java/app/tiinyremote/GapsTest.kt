package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.105: Gaps for the other five kinds of test; the three questions asked once. */
class GapsTest {
    private fun model(id: String, version: String, type: String = "Image-Text-to-Text", npu: Double = 48.0) =
        ModelInfo(id = id, name = id.substringAfterLast('/'), type = type, npuUsage = npu, loadTimeSec = null, status = "stopped", busy = false, versionLabel = version)

    @Test fun anUpdatedModelIsAGapInEveryKind() {
        // 24 Dec 2026: Qwen4-35B-A3B-Uncensored, Z-Image-Turbo and VoxCPM2 were updated; only Reference and Speed ran again.
        val unc = model("huihui-ai/Qwen4-35B-A3B-Uncensored", "20261224", npu = 63.0)
        val daisy = model("RadixArk/DaisyRose-27B-Turbo", "20261201", npu = 56.0)
        val small = model("TypeSafe/d3-lite", "20261224", type = "Text Classification", npu = 7.0)
        val image = model("Tongyi-MAI/Z-Image-Turbo", "20261224", type = "Text-to-Image", npu = 23.0)
        val blank = model("x/NoVersion", "")
        val models = listOf(unc, daisy, small, image, blank)
        val kept = mapOf(
            "translate:${unc.testKey}" to "20261211", "temperature:${unc.testKey}" to "20261211", "decision:${unc.testKey}" to "20261211",
            "translate:${daisy.testKey}" to "20261201", "decision:${small.testKey}" to "20261101", "translate:${blank.testKey}" to "1",
        )
        val day = 86_400_000L
        val updatedAt = mapOf(unc.id to 30 * day, image.id to 30 * day)
        fun facts(tried: Set<String> = emptySet()) = GapFacts(
            seen = { kept[it] }, tried = { it in tried }, updatedAt = { updatedAt[it] ?: 0L },
            translate = setOf(unc.id, daisy.id, blank.id), temperature = setOf(unc.id), decision = setOf(unc.id, small.id),
            reuse = mapOf(unc.id to 29 * day, daisy.id to 29 * day), memory = mapOf(unc.id to 29 * day, image.id to 29 * day, daisy.id to 31 * day),
        )
        val g = updatedGaps(models, facts())
        assertEquals(listOf(unc), g["translate"])            // DaisyRose's version is the one it was tested with
        assertEquals(listOf(unc), g["temperature"])
        assertEquals(listOf(small), g["decision"])           // only what still fits a decision model's place (9% of the NPU)
        assertEquals(listOf(unc), g["reuse"])                // measured the day before it was updated
        assertEquals(listOf(unc, image), g["memory"])        // every kind of model
        assertTrue(g.values.flatten().none { it.id == blank.id })   // no version in the list: unknown isn't old
        // Tried once per version: sent, it is no gap; the next update makes it one again.
        val tried = setOf(gapKey("translate", unc), gapKey("memory", image))
        val g2 = updatedGaps(models, facts(tried))
        assertFalse("translate" in g2)
        assertEquals(listOf(unc), g2["memory"])
        assertEquals("ver:translate:${unc.testKey}:20261224", gapKey("translate", unc))
        // A result measured after the update is none; one never seen updated neither.
        assertTrue(updatedGaps(listOf(daisy), facts()).isEmpty())
    }

    @Test fun theGapsAreCountedByKind() {
        val p = GapPlan(reference = 1, pairs = 2, blocks = 5, seconds = 3600, updated = mapOf("translate" to 1, "memory" to 3))
        assertEquals(7, p.open)
        assertTrue(p.summary().startsWith("7 open in 5 blocks: 1 Reference, 2 speed pairs, 3 Memory, 1 Translate; about "))
        assertEquals("Gaps · Reuse check, 1 updated model", gapTitle("reuse", 1))
        assertEquals("Gaps · Translate test, 3 updated models", gapTitle("translate", 3))
        assertEquals(listOf(9, 8, 8, 4, 4), GAP_KINDS.map { gapBlock(it) })
        assertEquals(GAP_KINDS.sorted(), GAP_KINDS)   // alphabetical, as on the Tests page
    }

    @Test fun onlyTheShapeOfAnAnswerIsLogged() {
        // The Tailscale answer as the other project's code reads it; TiinyOS 0.1.60 repeated the API key in it.
        val answer = JSONObject().put("authenticated", true).put("enabled", false).put("backend_state", "NeedsLogin")
            .put("account", JSONObject().put("login_name", "someone@example.com")).put("ipv4", org.json.JSONArray().put("100.101.102.103"))
            .put("api_key", "sk-tiiny-0123456789abcdef").put("device_name", "tiiny-pocket").put("operation", JSONObject.NULL)
            .put("state", "sk-tiiny-0123456789abcdef0123456789")
            .put("peers", JSONObject().put("jakubs-phone.tail1234.ts.net", JSONObject().put("online", true)))
        val line = AskedOnce.line("Tailscale", "/api/v1/sys/tailscale", 200, answer.toString())
        assertTrue("authenticated: true" in line && "enabled: false" in line && "backend_state: \"NeedsLogin\"" in line)
        assertTrue("account: {login_name: text}" in line && "ipv4: [text ×1]" in line && "operation: none" in line)
        assertTrue("peers: {…: {online: true}}" in line)   // a name used as a key isn't a field's name
        for (secret in listOf("someone", "example.com", "100.101", "sk-tiiny", "tiiny-pocket", "jakubs", "ts.net")) assertFalse(secret, secret in line)
        assertTrue("state: text" in line)   // too long for a state: not shown, whatever the field is called
        assertEquals("Asked once for a planned part of the app (only read, nothing changed): Disk clean-up, GET /x -> HTTP 404 (9 characters, not JSON)",
            AskedOnce.line("Disk clean-up", "/x", 404, "Not Found"))
        assertEquals("{versions: [{notes: text, version: \"0.1.65\"} ×2]}",
            AskedOnce.shape(JSONObject("{\"versions\":[{\"version\":\"0.1.65\",\"notes\":\"Fixes\"},{\"version\":\"0.1.64\",\"notes\":\"x\"}]}")))
    }
}
