package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.9.7: one oldest NAS agent for everything sent as a job; each kind had a lowest version of its own. */
class OldAgentTest {
    @Test fun anOlderAgentIsSaidWithHowToUpdateIt() {
        for (v in listOf("2.0", "2.5.9", "2.9.62", "2.9.9")) {
            val why = NasAgent.tooOld(v)!!
            assertTrue(why, NasAgent.LOWEST in why && "it's $v" in why && "Set up NAS, step 5" in why)
        }
    }

    @Test fun theLowestAndEveryNewerOneGetJobs() {
        for (v in listOf(NasAgent.LOWEST, "2.10.1", "2.10.4", NasAgent.NEWEST, "3.0")) assertEquals(v, null, NasAgent.tooOld(v))
    }

    @Test fun anUnknownVersionIsNotRefused() {
        assertEquals(null, NasAgent.tooOld(""))
        assertEquals(null, NasAgent.tooOld("dev"))
    }

    @Test fun theAgentOfThisAppIsNotTooOld() = assertFalse(NasAgent.older(NasAgent.NEWEST, NasAgent.LOWEST))
}
