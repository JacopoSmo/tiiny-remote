package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Test

/** 📈 Telemetry (5.8.69, agent 2.9.21): how often the readings came, in words. */
class TelemetryPaceTest {
    private fun data(every: Int, fast: Int) = Telemetry.Data(emptyList(), every, true, fastSec = fast)

    @Test fun anOlderAgentReadsOnceAMinute() = assertEquals("one every minute", Telemetry.pace(data(60, 0)))

    @Test fun theNewAgentSaysItsPaceWhileBusy() =
        assertEquals("one every minute, every 15 seconds while the NPU is busy", Telemetry.pace(data(60, 15)))

    @Test fun aThinnedViewSaysItsStretch() =
        assertEquals("one every 14 minutes (of each stretch the highest)", Telemetry.pace(data(840, 15)))

    @Test fun theAgentsAnswerIsRead() {
        val d = Telemetry.parse("""{"cols":["t","hot","npu","npu_mem","cpu","ram","models","w"],"every_s":60,"fast_s":15,"hours":1,"rows":[],"on":true}""")
        assertEquals(15, d.fastSec)
        assertEquals(0, Telemetry.parse("""{"cols":["t"],"every_s":60,"rows":[],"on":true}""").fastSec)
    }

    @Test fun anOpenGraphReadsAgainAtTheAgentsPace() {
        assertEquals(60_000L, Telemetry.refreshMs(60))     // the last hour: a row a minute
        assertEquals(30_000L, Telemetry.refreshMs(15))     // never faster than every 30 s
        assertEquals(300_000L, Telemetry.refreshMs(900))   // a thinned week: every 5 minutes is enough
    }
}
