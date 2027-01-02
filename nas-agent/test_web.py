"""The agent's tests: parts/web.py."""
import unittest
import urllib.request
from unittest import mock

from agent_fixture import agent


class PrivateAddresses(unittest.TestCase):
    def test_private_and_public(self):
        for ip in ("192.168.3.143", "10.0.0.1", "127.0.0.1", "100.64.1.1", "::1", "::ffff:192.168.1.1"):
            self.assertTrue(agent.not_public(ip), ip)
        for ip in ("8.8.8.8", "1.1.1.1"):
            self.assertFalse(agent.not_public(ip), ip)


class Hardening2912(unittest.TestCase):
    def test_the_key_isnt_sent_down_to_plain_http(self):
        h = agent.KeyStaysHome()
        req = urllib.request.Request("https://nas.example/x", headers={"Authorization": "Bearer k"})
        down = h.redirect_request(req, None, 302, "Found", {}, "http://nas.example/x")
        self.assertNotIn("Authorization", {k.title() for k in down.headers})
        same = h.redirect_request(req, None, 302, "Found", {}, "https://nas.example/y")
        self.assertIn("Authorization", {k.title() for k in same.headers})


class Rebinding(unittest.TestCase):
    def test_connects_to_the_checked_address_only(self):
        answers = iter([[(2, 1, 6, "", ("93.184.216.34", 0))], [(2, 1, 6, "", ("192.168.1.1", 0))]])
        with mock.patch.object(agent.socket, "getaddrinfo", side_effect=lambda *a, **k: next(answers)):
            self.assertEqual("93.184.216.34", agent.public_address("rebind.example"))
            with self.assertRaises(RuntimeError):
                agent.public_address("rebind.example")


class Hardening(unittest.TestCase):
    def test_key_not_sent_to_another_host(self):
        h = agent.KeyStaysHome()
        req = agent.urllib.request.Request("http://tiiny.local/x", headers={"Authorization": "Bearer s"})
        new = h.redirect_request(req, None, 302, "Found", {}, "http://elsewhere.example/y")
        self.assertNotIn("Authorization", dict(new.header_items()))
        same = h.redirect_request(req, None, 302, "Found", {}, "http://tiiny.local/z")
        self.assertIn("Authorization", dict(same.header_items()))


class PlainHttpTest(unittest.TestCase):
    def test_plain_http_only_at_home(self):
        self.assertTrue(agent.plain_ok("https://ntfy.sh/topic"))
        self.assertTrue(agent.plain_ok("http://192.168.3.10:8090/tiiny"))
        self.assertTrue(agent.plain_ok("http://10.0.0.2"))
        self.assertTrue(agent.plain_ok("http://nas.local/x"))
        self.assertFalse(agent.plain_ok("http://134744072/x"))  # 8.8.8.8 written as one number
        self.assertFalse(agent.plain_ok("http://8.8.8.8/x"))
        self.assertFalse(agent.plain_ok("http:///x"))
        with self.assertRaises(RuntimeError):
            agent.plain_ok("http://no-such-host.invalid/x")
        with self.assertRaises(RuntimeError):
            agent.need_plain_ok("http://1.1.1.1/topic", "ntfy")


class Agent2911(unittest.TestCase):
    """2.9.11: the Tiiny's second address."""

    def test_the_tiiny_is_found_at_its_other_address(self):
        import socket
        listener = socket.socket()
        listener.bind(("127.0.0.1", 0))
        listener.listen(5)
        port = listener.getsockname()[1]
        dead, alive = "http://127.0.0.1:9", f"http://127.0.0.1:{port}"
        asked = []

        def http(url, data, headers, timeout, method=None):
            asked.append(url)
            if url.startswith(dead):
                raise urllib.error.URLError(ConnectionRefusedError("refused"))
            return 200, {}, b'{"data": []}'
        cfg = {"apps": {"normal": {"tiiny": {"url": dead, "url_alt": alive, "api_key": "k"}, "automations": []}}}
        agent.save(agent.CONFIG_F, cfg)
        agent.ALT_ACTIVE.clear()
        try:
            with mock.patch.object(agent, "http", http), mock.patch.object(agent, "log", lambda *_: None):
                self.assertEqual(agent.tiiny("/v1/models"), {"data": []})
                self.assertEqual(asked, [dead + "/v1/models", alive + "/v1/models"])
                # Everything that reads the setup now gets the address that answers.
                self.assertEqual(agent.config()["tiiny"]["url"], alive)
                asked.clear()
                agent.tiiny("/v1/models")
                self.assertEqual(asked, [alive + "/v1/models"])
            # No second address: said as before, nothing exchanged.
            agent.ALT_ACTIVE.clear()
            agent.save(agent.CONFIG_F, {"apps": {"normal": {"tiiny": {"url": dead, "api_key": "k"}, "automations": []}}})
            with mock.patch.object(agent, "http", http), self.assertRaises(RuntimeError):
                agent.tiiny("/v1/models")
            self.assertEqual(agent.ALT_ACTIVE, set())
        finally:
            agent.ALT_ACTIVE.clear()
            listener.close()


class Agent2917(unittest.TestCase):
    def test_connecting_has_its_own_short_limit(self):
        # An address nothing listens at: said at once as "not reached", whatever the request's own time limit.
        with self.assertRaises(urllib.error.URLError):
            agent.reach("http://127.0.0.1:9/x", 2)
        asked = []
        with mock.patch.object(agent, "reach", lambda url, s: asked.append((url, s))), \
                mock.patch.object(agent.HTTP_OPENER, "open", side_effect=OSError("stop here")):
            # Only for the Tiiny (tiiny() sets the limit), and only when the request may take longer than it.
            for limit, timeout in ((None, 600), (agent.CONNECT_S, 5), (agent.CONNECT_S, 600)):
                agent.CTX.connect_s = limit
                try:
                    with self.assertRaises(OSError):
                        agent.http("http://127.0.0.1:9/x", timeout=timeout)
                finally:
                    agent.CTX.connect_s = None
        self.assertEqual(asked, [("http://127.0.0.1:9/x", agent.CONNECT_S)])
