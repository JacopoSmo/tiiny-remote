package app.tiinyremote

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.Base64

/** The live NPU status: handshake with the key, messages read (a ping answered), a refusal turning it off. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class NpuFeedTest {
    private val server = ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
    private val base = "http://127.0.0.1:${server.localPort}"

    @After fun done() { NpuFeed.stop(); server.close() }

    private fun frame(op: Int, text: String): ByteArray {
        val d = text.toByteArray()
        return byteArrayOf((0x80 or op).toByte(), d.size.toByte()) + d
    }

    /** A Tiiny that accepts (checking the key), pings, then sends [message] every 100 ms. */
    private fun tiiny(message: String, answer: String = "101", seen: MutableList<String> = mutableListOf(), pong: MutableList<Int> = mutableListOf()) = Thread {
        server.accept().use { s ->
            val inp = s.getInputStream().bufferedReader(Charsets.ISO_8859_1)
            val head = generateSequence { inp.readLine() }.takeWhile { it.isNotEmpty() }.toList()
            seen.addAll(head)
            val key = head.first { it.startsWith("Sec-WebSocket-Key:") }.substringAfter(':').trim()
            val accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()))
            val out = s.getOutputStream()
            out.write("HTTP/1.1 $answer Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray())
            if (answer != "101") return@use
            out.write(frame(0x9, "hi"))
            repeat(20) { out.write(frame(0x1, message)); out.flush(); Thread.sleep(100) }
            pong.add(s.getInputStream().read() and 0x0F)
        }
    }.apply { isDaemon = true; start() }

    @Test fun readsTheStatus() {
        val seen = mutableListOf<String>()
        val pong = mutableListOf<Int>()
        tiiny("""{"devices":[{"util_percent":7}],"npu":{"status":"ready"}}""", seen = seen, pong = pong)
        var changed = 0
        NpuFeed.onChange = { changed++ }
        NpuFeed.status.keep(base, "secret-key")
        var o: org.json.JSONObject? = null
        for (i in 0 until 50) { o = NpuFeed.fresh(base); if (o != null) break; Thread.sleep(100) }
        assertNotNull(o)
        assertEquals(7, o!!.getJSONArray("devices").getJSONObject(0).getInt("util_percent"))
        // The key as the subprotocol (TiinyOS service 0.1.61 refused it as a Bearer header).
        assertTrue(seen.contains("Sec-WebSocket-Protocol: bearer, secret-key"))
        assertTrue(seen.none { it.startsWith("Authorization") })
        assertTrue(seen.first().startsWith("GET ${NpuFeed.PATH} "))
        assertEquals(1, changed) // the status didn't change after the first message
        assertNull(NpuFeed.fresh("http://10.0.0.9")) // another Tiiny's address: not this feed
    }

    @Test fun anOlderTiinyTurnsItOff() {
        tiiny("{}", answer = "404")
        NpuFeed.status.keep(base, "")
        Thread.sleep(800)
        assertNull(NpuFeed.fresh(base))
    }

    @Test fun messagesOfAnotherFormTurnItOff() {
        tiiny("""{"type":"hello"}""")
        NpuFeed.status.keep(base, "")
        Thread.sleep(800)
        assertNull(NpuFeed.fresh(base))
    }
}
