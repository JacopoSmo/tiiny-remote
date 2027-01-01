package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryFaultsTest {
    @Test fun faultsAreReadFromTheAgent() {
        val d = Telemetry.parse("""{"cols":["t","hot"],"rows":[[100,60]],"every_s":60,"on":true,
            "faults":[{"t":120.5,"code":"backend_failure","message":"The NPU backend failed.","models":["Sage"]},{"t":200,"code":"x","message":"","models":null}]}""")
        assertEquals(2, d.faults.size)
        assertEquals(120_500L, d.faults[0].at)
        assertEquals(listOf("Sage"), d.faults[0].models)
        assertTrue(d.faults[1].models.isEmpty())
    }

    @Test fun anOlderAgentHasNone() {
        assertTrue(Telemetry.parse("""{"cols":["t"],"rows":[]}""").faults.isEmpty())
    }

    @Test fun thePhonesOwnFaultsFillInWithoutAName() {
        val agent = listOf(Telemetry.Fault(1_000_000, "backend_failure", "", listOf("A")))
        val phone = listOf(NpuFault(1_030_000, listOf("A")), NpuFault(5_000_000, listOf("B")), NpuFault(10, listOf("old")))
        val all = Telemetry.withPhone(agent, phone, from = 500_000)
        assertEquals(listOf(1_000_000L, 5_000_000L), all.map { it.at })
        assertEquals("", all[1].code)
    }

    @Test fun aFaultInWords() {
        val line = Telemetry.faultLine(Telemetry.Fault(0, "backend_failure", "", listOf("Sage", "Qwen")))
        assertTrue(line.contains("NPU fault [backend_failure] · Sage, Qwen"))
        assertTrue(!Telemetry.faultLine(Telemetry.Fault(0, "", "", emptyList())).contains("["))
    }

    @Test fun heatHasOneScale() {
        val c = StatusColours.DARK
        assertEquals(null, heatColour(69.9, c))
        assertTrue(heatColour(70.0, c) != null && heatColour(70.0, c) != heatColour(80.0, c))
        assertEquals(heatColour(80.0, c), heatColour(95.0, c))
    }
}
