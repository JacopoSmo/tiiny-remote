package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 🔔 The rule for "NPU above / below a mark for a time" (5.8.67). The NAS agent's npu_alert_step has the same rule,
 * and its tests (Agent2920Alerts) the same readings and results: change both together.
 */
class AlertMathTest {
    /** Readings (seconds, load %, own work) through the rule; what was told, as (what, since s, told at s). */
    private fun steps(readings: List<Triple<Int, Int, Boolean>>, above: Int? = null, below: Int? = null, forS: Int = 60): List<Triple<AlertMath.What, Int, Int>> {
        val st = AlertMath.State()
        return readings.flatMap { (now, util, own) ->
            AlertMath.step(st, now * 1000L, util.toDouble(), own, above, below, forS * 1000L).map { Triple(it.what, (it.since / 1000).toInt(), now) }
        }
    }
    private fun r(now: Int, util: Int, own: Boolean = false) = Triple(now, util, own)
    private val start = AlertMath.What.ABOVE_START
    private val end = AlertMath.What.ABOVE_END
    private val quiet = AlertMath.What.BELOW

    @Test fun aboveIsToldAfterTheTimeAndEndsWhenBackUnder() {
        assertEquals(listOf(Triple(start, 15, 75), Triple(end, 15, 105)),
            steps(listOf(r(0, 10), r(15, 90), r(30, 95), r(60, 99), r(75, 99), r(90, 99), r(105, 20)), above = 80))
    }

    @Test fun aBreakStartsTheTimeAgain() {
        assertEquals(listOf(Triple(start, 45, 105)), steps(listOf(r(0, 90), r(30, 70), r(45, 90), r(90, 90), r(105, 90)), above = 80))
    }

    @Test fun ownWorkIsLeftAloneAndAStrangersToldOnceItIsNotOwn() {
        assertEquals(emptyList<Any>(), steps(listOf(r(0, 90, true), r(60, 90, true), r(120, 90, true), r(135, 10, true)), above = 80))
        assertEquals(listOf(Triple(start, 0, 75)), steps(listOf(r(0, 90, true), r(60, 90, true), r(75, 90), r(90, 90)), above = 80))
    }

    @Test fun belowOnlyAfterItWasBusyAndOncePerQuietSpell() {
        assertEquals(emptyList<Any>(), steps(listOf(r(0, 0), r(60, 0), r(120, 0)), below = 5))
        assertEquals(listOf(Triple(quiet, 15, 75), Triple(quiet, 330, 390)),
            steps(listOf(r(0, 50), r(15, 0), r(60, 0), r(75, 0), r(300, 0), r(315, 40), r(330, 0), r(390, 0)), below = 5))
    }

    @Test fun belowIsNotToldWhenTheWorkThatEndedWasOwn() {
        assertEquals(emptyList<Any>(), steps(listOf(r(0, 50, true), r(15, 0), r(75, 0)), below = 5))
        assertEquals(listOf(Triple(quiet, 30, 90)), steps(listOf(r(0, 50, true), r(15, 50), r(30, 0), r(90, 0)), below = 5))
    }

    @Test fun aMarkThatIsOffSaysNothing() {
        assertEquals(emptyList<Any>(), steps(listOf(r(0, 100), r(600, 100), r(700, 0), r(1400, 0))))
    }

    @Test fun theAgentTellsOnlyWhenSetUpWithNtfyAndKnownToHaveAlerts() {
        assertTrue(Alerts.agentTells(true, "https://ntfy.example/t", setOf("telemetry", "alerts")))
        assertFalse(Alerts.agentTells(true, "https://ntfy.example/t", setOf("telemetry")))   // an agent before 2.9.20
        assertFalse(Alerts.agentTells(true, "https://ntfy.example/t", null))                 // not asked yet: the phone tells
        assertFalse(Alerts.agentTells(true, "", setOf("alerts")))                            // nowhere to tell
        assertFalse(Alerts.agentTells(false, "https://ntfy.example/t", setOf("alerts")))
        // Set up, but not reached for three minutes (the NAS switched off): the phone tells meanwhile (5.8.76).
        assertFalse(Alerts.agentTells(true, "https://ntfy.example/t", setOf("alerts"), silent = true))
        assertFalse(NasAgent.silentFor(null, 1_000_000L))                                    // it answers
        assertFalse(NasAgent.silentFor(1_000_000L, 1_000_000L + 60_000L))                    // a minute's gap isn't silence
        assertTrue(NasAgent.silentFor(1_000_000L, 1_000_000L + NasAgent.SILENT_MS))
    }

    @Test fun theAgentGetsTheMarksWithOffAsNull() {
        val o = Alerts.json(Alerts.Setup(on = true, heat = 75, above = 80, below = null, forS = 90, own = false))
        assertEquals(80, o.getInt("npu_above"))
        assertTrue(o.isNull("npu_below"))
        assertEquals(90, o.getInt("for_s"))
        assertEquals(75, o.getInt("heat"))
        assertFalse(o.getBoolean("own"))
    }

    @Test fun alarmsAreReadFromTheAgentAndSaidInWords() {
        val d = Telemetry.parse("""{"cols":["t","hot","npu","npu_mem","cpu","ram","models"],"rows":[[60,50,10,20,5,30,2]],"every_s":60,"on":true,
            "alarms":[{"t":3600,"end":3720,"kind":"npu_above","limit":80,"peak":99.0},{"t":7200,"end":null,"kind":"heat","limit":75,"peak":78.5},
                      {"t":9000,"end":9060,"kind":"npu_below","limit":5,"peak":0.0}]}""")
        assertEquals(3, d.alarms.size)
        assertEquals(3_600_000L, d.alarms[0].at)
        assertEquals(3_720_000L, d.alarms[0].end)
        assertNull(d.alarms[1].end)
        assertTrue(Telemetry.alarmLine(d.alarms[0]).endsWith("NPU above 80 % (up to 99 %)"))
        assertTrue(Telemetry.alarmLine(d.alarms[1]).endsWith("still going on · heat above 75 °C (up to 78.5 °C)"))
        assertTrue(Telemetry.alarmLine(d.alarms[2]).endsWith("NPU below 5 %: it went quiet"))
        assertTrue(Telemetry.summary(d, 24).contains("Alarms: 3"))
        assertTrue(Telemetry.readings(d).contains("alarm_start,alarm_end,kind,mark,highest"))
        // An agent before 2.9.20 sends none.
        assertEquals(0, Telemetry.parse("""{"cols":["t"],"rows":[],"every_s":60,"on":true}""").alarms.size)
    }
}
