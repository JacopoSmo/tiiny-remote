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
