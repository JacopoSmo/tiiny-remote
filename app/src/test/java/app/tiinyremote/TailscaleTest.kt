package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.132: the Tiiny's own Tailscale, read and changed by button. */
class TailscaleTest {
    @Test fun `the answer of 25 Dec reads as not signed in`() {
        val s = Tailscale.stateOf(JSONObject("""{"account":null,"api_base_urls":{},"api_key":"k","authenticated":false,"backend_state":"NeedsLogin",
            "device_name":"tiiny","enabled":false,"ipv4":[],"ipv6":[],"operation":null,"self":null,"via_tailscale":false}"""))
        assertFalse(s.signedIn); assertFalse(s.on); assertNull(s.op)
        assertEquals("not signed in", Tailscale.line(s))
        assertEquals("tiiny", s.name)
    }

    @Test fun `a sign-in under way gives its link only when it leads to Tailscale`() {
        val good = Tailscale.opOf(JSONObject("""{"operation_id":"op-1","state":"waiting_for_login","login_url":"https://login.tailscale.com/a/abc"}"""))!!
        assertTrue(good.active); assertEquals("https://login.tailscale.com/a/abc", good.url); assertFalse(good.oddUrl)
        val odd = Tailscale.opOf(JSONObject("""{"operation_id":"op-2","state":"waiting_for_login","login_url":"https://login.tailscale.com.evil.example/a"}"""))!!
        assertEquals("", odd.url); assertTrue(odd.oddUrl)
        val over = Tailscale.opOf(JSONObject("""{"operation_id":"op-3","state":"failed","login_url":"https://login.tailscale.com/a/abc","error":"timed out"}"""))!!
        assertFalse(over.active); assertEquals("", over.url); assertEquals("timed out", over.error)
        // 5.8.133: switching off under way is no sign-in (the answer of 28 Dec 2026).
        assertTrue(good.signIn)
        assertFalse(Tailscale.opOf(JSONObject("""{"error":null,"login_url":null,"operation_id":"op-4","state":"running","type":"down"}"""))!!.signIn)
        // A sign-out still under way is not called a sign-in either.
        assertEquals("not signed in", Tailscale.line(Tailscale.stateOf(JSONObject("""{"authenticated":false,"enabled":false,"operation":{"operation_id":"op-5","state":"running","type":"down"}}"""))))
    }

    @Test fun `the status line names neither the account nor an address`() {
        val s = Tailscale.stateOf(JSONObject("""{"account":{"login_name":"someone@example.com"},"authenticated":true,"enabled":true,
            "ipv4":["100.101.102.103"],"self":{"dns_name":"pocket.tail1234.ts.net."},"via_tailscale":true,"backend_state":"Running"}"""))
        assertEquals("signed in, remote access on", Tailscale.line(s))
        assertEquals("someone@example.com", s.account); assertEquals("pocket", s.name); assertTrue(s.overTailscale)
        assertEquals(listOf("100.101.102.103"), s.addresses)
        val wait = Tailscale.stateOf(JSONObject("""{"authenticated":true,"enabled":true,"backend_state":"NeedsMachineAuth"}"""))
        assertTrue("let the Tiiny in" in Tailscale.line(wait))
    }

    @Test fun `each button has its request and switching off carries the confirmation`() {
        assertEquals("/login", Tailscale.request("login", false)!!.first)
        assertTrue(Tailscale.request("login", false)!!.second.getBoolean("return_login_url"))
        assertEquals("/enable", Tailscale.request("on", false)!!.first)
        assertFalse(Tailscale.request("off", false)!!.second.getBoolean("confirmed"))
        assertTrue(Tailscale.request("logout", true)!!.second.getBoolean("confirmed"))
        assertEquals("/operations/op-1/cancel", Tailscale.request("cancel", false, "op-1")!!.first)
        // An id that isn't one never becomes part of a path.
        assertNull(Tailscale.request("cancel", false, "../x y"))
        assertNull(Tailscale.request("restart", false))
    }

    @Test fun `the Tiiny's answers to a button are told apart`() {
        fun o(code: String) = JSONObject().put("detail", JSONObject().put("code", code).put("message", "No."))
        assertTrue(Tailscale.didOf("off", 409, o("remote_disconnect_confirmation_required")) is Tailscale.Did.Confirm)
        assertTrue(Tailscale.didOf("cancel", 404, o("operation_not_found")) is Tailscale.Did.Ok)
        assertTrue((Tailscale.didOf("login", 409, o("tailscale_busy")) as Tailscale.Did.No).why.startsWith("The Tiiny is still busy"))
        assertTrue((Tailscale.didOf("on", 404, JSONObject()) as Tailscale.Did.No).why.startsWith("This TiinyOS has no Tailscale"))
        assertTrue(Tailscale.didOf("on", 200, JSONObject()) is Tailscale.Did.Ok)
        assertEquals("No.", (Tailscale.didOf("on", 500, o("odd")) as Tailscale.Did.No).why)
    }
}
