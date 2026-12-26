package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.118: the wording trial for the web-and-files set (RouteTrial). */
class Step118Test {
    private fun choice(web: Double, files: Double, nothing: Double) =
        JSONObject().put("needs", JSONObject().put("probabilities", JSONObject().put("web", web).put("files", files).put("nothing", nothing)))

    @Test fun `the trial asks 64 requests, the remark only in a project's chat`() {
        val p = RouteTrial.probes()
        assertEquals(64, p.size)
        assertEquals(18, p.count { it.id.startsWith("1:") })
        assertEquals(18, p.count { it.id.startsWith("2:") })
        assertEquals(18, p.count { it.id.startsWith("3w:") })
        assertEquals(10, p.count { it.id.startsWith("3r:") })
        // Wording 1 is the set as it is asked today; the others don't say where the message stands.
        assertEquals(RouteCheck.SET[6].state, p.first { it.id == "1:6" }.state)
        assertTrue(p.filter { !it.id.startsWith("1:") }.none { it.state.startsWith(RouteCheck.PROJECT_PREFIX) })
        val spec = DecisionTest.spec(emptyList()).getJSONArray("probe")
        assertEquals(64, spec.length())
        assertEquals("needs", spec.getJSONArray(0).getJSONObject(2).keys().next())
    }

    @Test fun `each wording is judged by what the app would do`() {
        // A model that answers every wording perfectly: all needed searches kept, none needless.
        val perfect = RouteTrial.lines { id ->
            val (w, i) = id.split(":").let { it[0] to it[1].toInt() }
            val case = RouteCheck.SET[i]
            when (w) {
                "3w" -> JSONObject().put("web", JSONObject().put("noul", if (case.want == "web") 0.9 else 0.05))
                "3r" -> JSONObject().put("remark", JSONObject().put("noul", if (case.want == "nothing") 0.9 else 0.1))
                else -> choice(if (case.want == "web") 0.9 else 0.05, if (case.want == "files") 0.9 else 0.05, if (case.want == "nothing") 0.9 else 0.05)
            }
        }
        assertEquals("Wording 1 (as today): needed searches kept 12 of 12, needless searches 0 of 16", perfect[0])
        assertEquals("Wording 2 (the answers described by the message alone): needed searches kept 12 of 12, needless searches 0 of 16", perfect[1])
        // Wording 3 searches a project's files unless the message is only a remark: so also for the one web question asked there.
        assertEquals("Wording 3 (two yes-or-no questions): needed searches kept 12 of 12, needless searches 1 of 16", perfect[2])
        assertEquals("– (project) Is the Gotthard road tunnel open right now? → web expected; needs the web 90%, only a remark 10%: the files searched needlessly", perfect[3])
        assertEquals(4, perfect.size)
        // As d3-lite answered on 26 Dec: every files message "nothing"; the web ones right. Six needed searches lost.
        val asNow = RouteTrial.lines { id ->
            val case = RouteCheck.SET[id.substringAfter(":").toInt()]
            if (id.startsWith("1:")) (if (case.want == "web") choice(0.9, 0.05, 0.05) else choice(0.2, 0.05, 0.75)) else null
        }
        assertEquals("Wording 1 (as today): needed searches kept 6 of 12, needless searches 0 of 16", asNow[0])
        assertEquals("– (project) When does the contract end? → files expected; web 20%, files 5%, nothing 75%: the needed search left out", asNow[1])
        // No answer at all: everything is searched, as without the switch: nothing lost, every needless search made.
        assertTrue("Wording 2 (the answers described by the message alone): needed searches kept 12 of 12, needless searches 16 of 16" in asNow)
        assertTrue(asNow.any { it.endsWith("needs the web no answer, only a remark no answer: the web searched needlessly, the files searched needlessly") })
    }

    @Test fun `the trial is kept in words, also when it comes from the NAS as raw answers`() {
        val r = DecisionRecord(1L, "v/d3", "d3", "classify", 18, 18, 0.1, 0, 7.0, misses = emptyList(), trial = listOf("Wording 1 (as today): needed searches kept 6 of 12, needless searches 0 of 16"))
        assertEquals(r, DecisionRecord.from(r.json()))
        assertTrue(r.missed().startsWith("Wording trial for web and files:\nWording 1"))
        val nas = DecisionRecord.from(JSONObject().put("id", "v/d3").put("name", "d3").put("kind", "classify").put("right", 18)
            .put("probe", JSONObject().put("1:0", choice(0.9, 0.05, 0.05)).put("1:1", JSONObject.NULL)))
        assertEquals(3, nas.trial!!.count { it.startsWith("Wording ") })
        assertEquals("2.9.48", NasAgent.NEWEST)
    }
}
