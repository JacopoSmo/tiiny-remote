package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AgentVersionTest {
    @Test
    fun appKnowsTheAgentItComesWith() {
        val agent = listOf(File("../nas-agent/agent.py"), File("nas-agent/agent.py")).first { it.exists() }
        val v = Regex("^VERSION = \"([0-9.]+)\"", RegexOption.MULTILINE).find(agent.readText())!!.groupValues[1]
        assertEquals("NasAgent.NEWEST must match nas-agent/agent.py", v, NasAgent.NEWEST)
    }

    @Test
    fun olderIsOutdated() {
        assertTrue(NasAgent.outdated("2.5.1"))
        assertTrue(NasAgent.outdated("2.4"))
        assertFalse(NasAgent.outdated(NasAgent.NEWEST))
        assertFalse(NasAgent.outdated("9.0"))
        assertFalse(NasAgent.outdated(""))
    }
}

class WithoutThinkingTest {
    @Test
    fun thinkingGoes() {
        assertEquals("Hi", "<think>hm</think>Hi".withoutThinking().trim())
        assertEquals("Hi", "hm, the template opened it</think>Hi".withoutThinking().trim())
        assertEquals("", "<think>cut off".withoutThinking().trim())
        assertEquals("plain", "plain".withoutThinking())
    }
}
