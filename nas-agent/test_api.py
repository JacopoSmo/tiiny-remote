"""The agent's tests: parts/api.py."""
import json
import os
import threading
import time
import unittest
import urllib.request
from unittest import mock

from agent_fixture import agent, serve, setup_app, job, finished


class Endpoints(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        agent.TOKEN = os.environ["AGENT_TOKEN"]
        cls.srv = serve(agent.Handler)

    def req(self, method, path, body=None, token=True):
        data = json.dumps(body).encode() if body is not None else None
        r = urllib.request.Request(f"http://127.0.0.1:{self.srv.server_port}{path}", data=data, method=method,
                                   headers={"Authorization": "Bearer " + agent.TOKEN} if token else {})
        try:
            with urllib.request.urlopen(r, timeout=10) as resp:
                return resp.status, json.loads(resp.read() or b"{}")
        except urllib.error.HTTPError as e:
            return e.code, json.loads(e.read() or b"{}")

    def test_log_for_the_app(self):
        t0 = time.time()
        agent.log("a line for the app")
        code, o = self.req("GET", f"/log?since={t0 - 1}")
        self.assertEqual(code, 200)
        self.assertIn("a line for the app", [m for _, m in o["lines"]])
        self.assertEqual(self.req("GET", f"/log?since={o['now'] + 1}")[1]["lines"], [])

    def test_hold(self):
        setup_app()
        j = job("chat", {"model": "Q/Big", "prompt": "hi"})
        self.assertEqual(self.req("POST", "/hold", {"seconds": 99999, "why": "chat"})[0], 200)
        self.assertLessEqual(agent.HOLD["normal"], time.time() + agent.HOLD_MAX_S + 1)  # capped
        self.assertIsNone(agent.next_job())                                           # the phone has the Tiiny
        self.assertEqual(self.req("POST", "/hold", {"seconds": "x"})[0], 400)
        self.assertEqual(self.req("DELETE", "/hold")[0], 200)
        self.assertEqual(agent.next_job()["id"], j["id"])
        self.assertEqual(self.req("POST", "/hold", {"seconds": 5}, token=False)[0], 401)
        agent.delete_job(j["id"])

    def test_jobs_over_http(self):
        setup_app()
        code, j = self.req("POST", "/jobs", {"kind": "chat", "when": "night", "spec": {"model": "Q/Big", "prompt": "hi"}, "title": "Hello"})
        self.assertEqual(code, 202)
        self.assertNotIn("spec", j)
        code, lst = self.req("GET", "/jobs")
        self.assertEqual([x["id"] for x in lst["jobs"]], [j["id"]])
        code, _ = self.req("POST", f"/jobs/{j['id']}/stop", {"now": False})
        self.assertEqual(finished(j["id"])["status"], "stopped")
        code, _ = self.req("DELETE", f"/jobs/{j['id']}")
        self.assertEqual(code, 200)
        self.assertEqual(self.req("GET", "/jobs")[1]["jobs"], [])
        # Without the token: nothing.
        self.assertEqual(self.req("GET", "/jobs", token=False)[0], 401)
        # What isn't there says so (2.10.2: the answer's text was "ok").
        for method, path in (("DELETE", "/jobs/none"), ("POST", "/jobs/none/stop"), ("POST", "/jobs/none/retry"), ("POST", "/jobs/none/now"), ("POST", "/run/none/stop")):
            code, out = self.req(method, path, {})
            self.assertEqual((code, "ok" in out, bool(out.get("error"))), (404, False, True), path)
        # A file name that tries to leave the job's folder isn't served.
        self.assertEqual(self.req("GET", "/jobs/abc/files/..%2Fconfig.json")[0], 404)

    def test_delete_runs(self):
        setup_app()
        agent.save(agent.RUNS_F, [{"id": "r1", "app": "normal"}, {"id": "r2", "app": "normal"}, {"id": "r1", "app": "exp"}])
        code, out = self.req("DELETE", "/runs?id=r1")
        self.assertEqual(out["deleted"], 1)
        left = agent.load(agent.RUNS_F, [])
        self.assertEqual([(r["id"], r["app"]) for r in left], [("r2", "normal"), ("r1", "exp")])


class Watch295(unittest.TestCase):
    """2.9.5: reading in parts, the token lockout, kept automations, old results, the Tiiny restarting."""

    def test_lockout(self):
        h = mock.MagicMock()
        h.client_address = ("203.0.113.9", 1)
        h.headers = {"Authorization": "Bearer wrong"}
        h.encrypted.return_value = False
        with mock.patch.object(agent.time, "sleep"):
            for _ in range(agent.FAIL_MAX):
                self.assertFalse(agent.Handler.authorized(h))
            h.reply.reset_mock()
            self.assertFalse(agent.Handler.authorized(h))  # locked: a wrong token gets no answer at all
            h.reply.assert_not_called()
            h.headers = {"Authorization": "Bearer " + agent.TOKEN}
            self.assertTrue(agent.Handler.authorized(h))   # the right token still gets in
        agent.FAILS.clear()

    def test_empty_list_kept(self):
        with agent.LOCK:
            agent.save(agent.CONFIG_F, {"apps": {"normal": {"automations": [{"id": "a"}, {"id": "b"}]}}})
        h = mock.MagicMock()
        h.route.return_value = "/config"
        h.authorized.return_value = True
        h.body.return_value = {"automations": [], "allow_empty": False}
        agent.CTX.app = "normal"
        agent.Handler.do_PUT(h)
        self.assertEqual(h.reply.call_args[0][0], 409)
        h.body.return_value = {"automations": [], "allow_empty": True}
        agent.Handler.do_PUT(h)
        self.assertEqual(h.reply.call_args[0][0], 200)


class Agent296(unittest.TestCase):
    """2.9.6: a lockout from many addresses, the night check's limit, load ahead after a busy minute."""

    def tearDown(self):
        agent.FAILS.clear()
        agent.FAILS_ALL.clear()

    def test_lockout_many_addresses(self):
        h = mock.MagicMock()
        h.headers = {"Authorization": "Bearer wrong"}
        h.encrypted.return_value = False
        with mock.patch.object(agent.time, "sleep"):
            for i in range(agent.FAIL_ALL):
                h.client_address = (f"203.0.{i // 250}.{i % 250}", 1)
                agent.Handler.authorized(h)
            h.client_address = ("198.51.100.7", 1)  # a new address: already no answer to a wrong token
            h.reply.reset_mock()
            self.assertFalse(agent.Handler.authorized(h))
            h.reply.assert_not_called()
            h.headers = {"Authorization": "Bearer " + agent.TOKEN}
            self.assertTrue(agent.Handler.authorized(h))


class Agent2910(unittest.TestCase):
    def test_a_slow_answer_is_logged(self):
        srv = agent.Server(("127.0.0.1", 0), agent.Handler)
        threading.Thread(target=srv.serve_forever, daemon=True).start()
        said = []
        try:
            with mock.patch.object(agent, "SLOW_S", 0.2), mock.patch.object(agent, "log", said.append), \
                    mock.patch.object(agent, "public_temps", lambda: time.sleep(0.5) or {}):
                rq = urllib.request.Request(f"http://127.0.0.1:{srv.server_address[1]}/temps", headers={"Authorization": "Bearer " + agent.TOKEN})
                urllib.request.urlopen(rq, timeout=10).read()
                urllib.request.urlopen(f"http://127.0.0.1:{srv.server_address[1]}/health", timeout=10).read()
                time.sleep(0.2)
            slow = [s for s in said if s.startswith("Slow answer")]
            self.assertEqual(len(slow), 1)  # /temps, not the quick /health
            self.assertIn("GET /temps", slow[0])
        finally:
            srv.shutdown()
            srv.server_close()
