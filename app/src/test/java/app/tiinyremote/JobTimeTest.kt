package app.tiinyremote

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class JobTimeTest {
    @Test
    fun unitsOfWork() {
        val speed = JSONObject().put("runs", 2).put("pairs", JSONArray(listOf(JSONObject(), JSONObject(), JSONObject())))
        assertEquals("speed" to 6.0, JobTime.units("speed", speed))
        val graded = JSONObject().put("models", JSONArray(listOf(JSONObject(), JSONObject())))
            .put("tasks", JSONArray(listOf(JSONObject().put("check", "math153"), JSONObject())))
        assertEquals("quality" to 4.0, JobTime.units("quality", graded))
        val checked = JSONObject().put("models", JSONArray(listOf(JSONObject())))
            .put("tasks", JSONArray(listOf(JSONObject().put("check", "math153"))))
        assertEquals("quality-checked" to 1.0, JobTime.units("quality", checked))
    }
}

class DerivedSpeedTest {
    @Test
    fun firstWordAndDraftGain() {
        val r = SpeedRecord.from(
            org.json.JSONObject().put("big", "B").put("small", "S").put("big_rate", 10.0).put("small_rate", 20.0)
                .put("big_decode", 12.0).put("big_code_decode", 30.0).put("at", 1L),
        )
        val p = PairStats.of(listOf(r)).single()
        assertEquals(300 / 10.0 - 300 / 12.0, p.firstWait, 1e-9)
        assertEquals(2.5, p.draftGain, 1e-9)
    }
}
