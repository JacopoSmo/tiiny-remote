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

class DerivedPerTestTest {
    @Test
    fun aTestWithoutTimingsDoesntMix() {
        fun rec(at: Long, rate: Double, dec: Double?) = SpeedRecord.from(
            org.json.JSONObject().put("big", "B").put("small", "S").put("big_rate", rate).put("small_rate", 20.0).put("at", at)
                .apply { if (dec != null) put("big_decode", dec) },
        )
        val p = PairStats.of(listOf(rec(1, 30.0, null), rec(2, 10.0, 12.0))).single()
        assertEquals(300 / 10.0 - 300 / 12.0, p.firstWait, 1e-9)
        // 5.8.29: the pair says when it was last tested (a new test only moved the averages).
        assertEquals(2L, p.last)
        assertEquals(2, p.tests)
    }

    @Test
    fun telemetryIsReadByColumnNameWithGapsKept() {
        val d = Telemetry.parse("""{"cols":["t","hot","npu","npu_mem","cpu","ram","models","later"],"every_s":300,"on":false,
            "rows":[[1000,70.2,37,25,9.3,23.2,2,1],[1060,null,null,null,null,null,0,1]]}""")
        assertEquals(2, d.rows.size)
        assertEquals(300, d.everySec)
        assertEquals(false, d.on)
        assertEquals(1_000_000L, d.rows[0].at)
        assertEquals(70.2, d.rows[0].hot, 1e-9)
        assertEquals(2, d.rows[0].models)
        assertEquals(true, d.rows[1].hot.isNaN())
        assertEquals(Triple(70.2, 70.2, 70.2), Telemetry.span(d.rows.map { it.hot }))
        assertEquals(null, Telemetry.span(listOf(Double.NaN)))
        // 5.8.31: no watts from an agent that doesn't send them; the readings to share keep a gap empty.
        assertEquals(true, d.rows[0].w.isNaN())
        val w = Telemetry.parse("""{"cols":["t","hot","npu","npu_mem","cpu","ram","models","w"],"rows":[[1000,70.2,37,25,9.3,23.2,2,18.4],[1060,null,null,null,null,null,0,null]]}""")
        assertEquals(18.4, w.rows[0].w, 1e-9)
        val lines = Telemetry.readings(w).split("\n")
        assertEquals("time,hottest_c,npu_w,npu_percent,npu_memory_percent,cpu_percent,ram_percent,models_loaded", lines[0])
        assertEquals(true, lines[1].endsWith(",70.2,18.4,37.0,25.0,9.3,23.2,2"))
        assertEquals(true, lines[2].endsWith(",,,,,,,0"))
        assertEquals(true, Telemetry.summary(w, 1).contains("NPU power: low 18.4, average 18.4, high 18.4 W"))
    }

    @Test
    fun theLastThreeSpeedTestsAreWholeRounds() {
        fun r(at: Long, big: String) = SpeedRecord(at, big, "h", 5, 10.0, 20.0, 15.0, 3.0, 0)
        val all = listOf(r(1, "a"), r(2, "b"), r(2, "c"), r(3, "d"), r(4, "e"))
        assertEquals(listOf("e", "d", "b", "c"), lastSpeed(all).map { it.big })
    }

    @Test
    fun aSilentNasIsAskedAfter1And3And5MinutesThenTakenAsOff() {
        // 5.8.31: 1, 3 and 5 minutes (3, 5 and 8 before).
        assertEquals(listOf(1, 3, 5, null), (1..4).map { HelperNas.minutesFor(it) })
    }
}
