"""The agent's tests: parts/watch.py."""
import time
import unittest
from unittest import mock

from agent_fixture import agent


class NpuCheck(unittest.TestCase):
    """2.9.14: the last fault stays in the Tiiny's status; an old one isn't a failure of tonight's check."""

    def test_no_fault(self):
        self.assertEqual(agent.npu_check({}), (True, "no fault reported"))

    def setUp(self):
        self.keep = agent.FAULT_SEEN["map"]
        agent.FAULT_SEEN["map"] = {}

    def tearDown(self):
        agent.FAULT_SEEN["map"] = self.keep

    def test_old_fault_is_fine_and_dated(self):
        agent.fault_seen_note(1000.0, 50_000.0)
        ok, detail = agent.npu_check({"reason": {"code": "backend_failure", "message": "The NPU backend failed."}, "started_at": 1000.0}, now=50_000.0 + 5 * 3600)
        self.assertTrue(ok)
        self.assertIn("backend_failure", detail)
        self.assertIn("no new fault", detail)

    def test_fresh_fault_fails(self):
        agent.fault_seen_note(1000.0, 50_000.0)
        ok, detail = agent.npu_check({"failure": {"code": "x", "message": "y"}, "started_at": 1000.0}, now=50_000.0 + 600)
        self.assertFalse(ok)
        self.assertTrue(detail.startswith("fault seen on "))

    def test_the_tiinys_clock_is_not_trusted(self):
        """2.9.23: a fault stamped by a Tiiny whose clock ran 7 h ahead is fresh for an hour after the agent saw it,
        not for eight; and one stamped far in the past by a slow clock is still fresh when the agent has just seen it."""
        now = 1_800_000_000.0
        ahead = {"reason": {"code": "x", "message": "y"}, "started_at": now + 7 * 3600}
        agent.fault_seen_note(ahead["started_at"], now)
        self.assertFalse(agent.npu_check(ahead, now=now + 600)[0])
        self.assertTrue(agent.npu_check(ahead, now=now + 3700)[0])
        behind = {"reason": {"code": "x", "message": "y"}, "started_at": now - 9 * 3600}
        agent.fault_seen_note(behind["started_at"], now)
        self.assertFalse(agent.npu_check(behind, now=now + 60)[0])

    def test_a_fault_that_stood_before_the_agent_watched_is_not_new(self):
        n = {"reason": {"code": "pcie_hdma_timeout", "message": "t"}, "started_at": 1_797_423_113.9}
        ok, detail = agent.npu_check(n, now=1_797_423_200.0)          # never seen: the night check before the watcher
        self.assertTrue(ok)
        self.assertIn("stood in the Tiiny's status when the agent started", detail)
        agent.fault_seen_note(n["started_at"], 0.0)                    # the watcher's first look
        self.assertTrue(agent.npu_check(n, now=1_797_423_200.0)[0])

    def test_the_watcher_takes_a_different_stamp_as_a_new_fault_even_an_earlier_one(self):
        keep = (agent.tiiny, agent.tell_all, agent.fault_keep, dict(agent.TIINY_SEEN), dict(agent.STATUS_REST), dict(agent.STATUS_ASKED))
        agent.save(agent.CONFIG_F, {"apps": {"normal": {"tiiny": {"url": "http://127.0.0.1:9", "api_key": "k"}, "automations": []}}})
        st = {"npu": {"reason": {"code": "a", "message": "b"}, "started_at": 5000.0}}
        told, kept = [], []
        agent.tiiny = lambda path, **k: st if path.endswith("/npu/status") else {"instances": {"running": [{"model_id": "x/Big"}]}}
        agent.tell_all = lambda title, text: told.append(title)
        agent.fault_keep = lambda at, reason, models: kept.append(at)
        agent.TIINY_SEEN.clear()
        try:
            agent.tiiny_watch_tick()                    # standing at the start: no news
            self.assertEqual(told, [])
            self.assertEqual(agent.fault_seen(5000.0), 0.0)
            st["npu"]["started_at"] = 4000.0            # the Tiiny's clock was put right: the next fault is stamped earlier
            before = time.time()
            agent.tiiny_watch_tick()
            self.assertEqual(told, ["The Tiiny's NPU restarted"])
            self.assertGreaterEqual(agent.fault_seen(4000.0), before)
            self.assertGreaterEqual(kept[-1], before)   # the graph's mark at the agent's time, not the Tiiny's
            agent.tiiny_watch_tick()                    # the same fault again: once
            self.assertEqual(len(told), 1)
            # A job that began before the agent saw it gets it; one that began after doesn't.
            self.assertEqual(agent.npu_fault(before - 5)["code"], "a")
            self.assertIsNone(agent.npu_fault(time.time() + 5))
        finally:
            agent.tiiny, agent.tell_all, agent.fault_keep = keep[0], keep[1], keep[2]
            for d, k in ((agent.TIINY_SEEN, keep[3]), (agent.STATUS_REST, keep[4]), (agent.STATUS_ASKED, keep[5])):
                d.clear()
                d.update(k)

    def test_fault_without_time_fails(self):
        self.assertEqual(agent.npu_check({"reason": {"code": "x", "message": ""}}), (False, "fault: x"))


class Watch295(unittest.TestCase):
    def test_restart_seen(self):
        agent.TIINY_SEEN.clear()
        cfgs = {"normal": {"tiiny": {"url": "http://t"}, "ntfy_url": "https://n/x"}}
        state = {"up": True, "ids": ["Q/Big"], "busy": False}

        def tiiny(path, *a, **k):
            if not state["up"]:
                raise RuntimeError("The Tiiny can't be reached from the NAS (timed out).")
            if state["busy"]:
                raise RuntimeError("The Tiiny didn't answer (HTTP 503, also when tried again)")
            if path.endswith("/running"):
                return {"instances": {"running": [{"model_id": m} for m in state["ids"]], "pending": []}}
            return {"npu": {}}
        with mock.patch.object(agent, "configs", return_value=cfgs), mock.patch.object(agent, "tiiny", tiiny), \
                mock.patch.object(agent, "notify") as told:
            agent.tiiny_watch_tick()
            # Busy (the phone loading a model) isn't away: no push.
            state["busy"] = True
            agent.tiiny_watch_tick(); agent.tiiny_watch_tick()
            state.update(busy=False, ids=[])
            agent.tiiny_watch_tick()
            self.assertEqual(told.call_count, 0)
            state["ids"] = ["Q/Big"]
            agent.tiiny_watch_tick()
            # Away twice, then back with nothing loaded: one push.
            state["up"] = False
            agent.tiiny_watch_tick(); agent.tiiny_watch_tick()
            state.update(up=True, ids=[])
            agent.tiiny_watch_tick()
            self.assertEqual(told.call_count, 1)
            agent.tiiny_watch_tick()
            self.assertEqual(told.call_count, 1)


class Agent296(unittest.TestCase):
    def test_night_check_limit(self):
        clock = [0.0]

        def slow(c):
            clock[0] += 60  # each mailbox takes a minute
        cfg = {"imaps": [{"host": f"m{i}"} for i in range(4)]}
        with mock.patch.object(agent, "config", return_value=cfg), mock.patch.object(agent, "tiiny", return_value={}), \
                mock.patch.object(agent, "tiiny_host", return_value=""), mock.patch.object(agent, "mailboxes", return_value=cfg["imaps"]), \
                mock.patch.object(agent, "mail_check", slow), mock.patch.object(agent.time, "monotonic", lambda: clock[0]):
            r = agent.night_check("normal")
        late = [i for i in r["items"] if "not tested in time" in i["detail"]]
        self.assertEqual(len(late), 2)


class Agent297(unittest.TestCase):
    """2.9.7: a locked Tiiny (502) is one night-check item, and the NPU isn't asked."""

    def test_locked_is_one_item(self):
        asked = []

        def fake(path, **kw):
            asked.append(path)
            raise RuntimeError("The Tiiny didn't answer (HTTP 502, also when tried again)")
        with mock.patch.object(agent, "config", return_value={}), mock.patch.object(agent, "tiiny", fake), \
                mock.patch.object(agent, "tiiny_host", return_value=""), mock.patch.object(agent, "mailboxes", return_value=[]):
            r = agent.night_check("normal")
        bad = [i for i in r["items"] if not i["ok"]]
        self.assertEqual([i["name"] for i in bad], ["Tiiny"])
        self.assertEqual(bad[0]["detail"], agent.LOCKED_TEXT)
        self.assertNotIn("/api/v1/npu/status", asked)


class Agent299(unittest.TestCase):
    def test_calendar_with_one_failed_is_not_ticked(self):
        cfg = {"ics_urls": ["https://a.example/x.ics", "https://b.example/y.ics"]}
        answer = "Events today:\n09:00 Standup [Work]\n(calendar 2 couldn't be read (URLError))"
        with mock.patch.object(agent, "config", return_value=cfg), mock.patch.object(agent, "tiiny", side_effect=RuntimeError("off")), \
                mock.patch.object(agent, "tiiny_host", return_value=""), mock.patch.object(agent, "mailboxes", return_value=[]), \
                mock.patch.object(agent, "read_calendar", return_value=answer):
            r = agent.night_check("normal")
        cal = [i for i in r["items"] if i["name"] == "Calendar"]
        self.assertEqual(len(cal), 1)
        self.assertFalse(cal[0]["ok"])


class Agent2917(unittest.TestCase):
    def test_an_npu_fault_alone_is_not_the_tiiny_restarting(self):
        agent.TIINY_SEEN.clear()
        cfgs = {"normal": {"tiiny": {"url": "http://t"}, "ntfy_url": "https://n/x"}}
        state = {"npu": {}}

        def tiiny(path, *a, **k):
            if path.endswith("/running"):
                return {"instances": {"running": [{"model_id": "Q/Big"}], "pending": []}}
            return {"npu": state["npu"]}
        with mock.patch.object(agent, "configs", return_value=cfgs), mock.patch.object(agent, "tiiny", tiiny), \
                mock.patch.object(agent, "log", lambda *_: None), mock.patch.object(agent, "fault_keep", lambda *a: None), \
                mock.patch.object(agent, "tell_all") as told:
            agent.tiiny_watch_tick()
            state["npu"] = {"reason": {"code": "pcie_hdma_timeout", "message": "The NPU PCIe HDMA transfer timed out."}, "started_at": time.time()}
            agent.tiiny_watch_tick()
            title, text = told.call_args[0]
            self.assertEqual(title, "The Tiiny's NPU restarted")
            self.assertIn("pcie_hdma_timeout", text)
            self.assertIn("The Tiiny itself kept answering", text)
            self.assertNotIn("locked", text)
            agent.tiiny_watch_tick()
            self.assertEqual(told.call_count, 1)
