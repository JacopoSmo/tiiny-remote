"""The agent's tests: parts/store.py."""
import os
import tempfile
import time
import unittest
from unittest import mock

from agent_fixture import agent, setup_app


class Hardening2912(unittest.TestCase):
    def test_two_threads_change_the_address_once(self):
        setup_app()
        cfg = agent.configs()["normal"]
        cfg["tiiny"]["url_alt"] = cfg["tiiny"]["url"].replace("127.0.0.1", "localhost")
        agent.save(agent.CONFIG_F, {"apps": {"normal": cfg}})
        agent.CONFIG_CACHE.clear()
        agent.ALT_ACTIVE.discard("normal")
        first = agent.config()["tiiny"]["url"]
        try:
            self.assertTrue(agent.other_address(first))             # the first thread changes over
            self.assertIn("normal", agent.ALT_ACTIVE)
            self.assertTrue(agent.other_address(first))             # the second failed at the same address: tries again,
            self.assertIn("normal", agent.ALT_ACTIVE)               # and doesn't change back
        finally:
            agent.ALT_ACTIVE.discard("normal")
            agent.CONFIG_CACHE.clear()


class NightAndCache(unittest.TestCase):
    def test_config_read_again_when_the_file_changes(self):
        d = tempfile.mkdtemp()
        f = os.path.join(d, "config.json")
        with mock.patch.object(agent, "CONFIG_F", f):
            agent.save(f, {"apps": {"normal": {"x": 1}}})
            self.assertEqual(1, agent.configs()["normal"]["x"])
            agent.configs()["normal"]["x"] = 5  # a caller changing its copy
            self.assertEqual(1, agent.configs()["normal"]["x"])
            os.utime(f, ns=(1, 1))
            agent.save(f, {"apps": {"normal": {"x": 2}}})
            self.assertEqual(2, agent.configs()["normal"]["x"])


class EventsTest(unittest.TestCase):
    def test_wait_hears_a_change_of_its_app_only(self):
        seq, _ = agent.wait_events(10**9, "normal", timeout=0)  # agent restarted: answers at once
        start = agent.EVENTS["seq"]
        agent.bump("runs", "exp")
        seq, kinds = agent.wait_events(start, "normal", timeout=0.1)
        self.assertEqual(kinds, [])
        agent.bump("jobs", "normal")
        seq, kinds = agent.wait_events(start, "normal", timeout=0.1)
        self.assertEqual(kinds, ["jobs"])
        self.assertGreater(seq, start)

    def test_features_name_wait_and_rotate(self):
        self.assertIn("wait", agent.FEATURES)
        self.assertIn("rotate", agent.FEATURES)


class Hardening294(unittest.TestCase):
    def test_damaged_file_moved_aside(self):
        p = os.path.join(agent.DATA, "damaged-test.json")
        with open(p, "w", encoding="utf-8") as f:
            f.write('{"cut sho')
        self.assertEqual(agent.load(p, {"x": 1}), {"x": 1})
        self.assertFalse(os.path.exists(p))
        self.assertTrue(os.path.exists(p + ".bad"))
        agent.save(p, {"y": 2})
        self.assertEqual(agent.load(p, {}), {"y": 2})


class Watch295(unittest.TestCase):
    def test_old_results_go(self):
        with agent.LOCK:
            agent.save(agent.RUNS_F, [{"id": "old", "at": (time.time() - 100 * 86400) * 1000}, {"id": "new", "at": time.time() * 1000}])
        agent.add_run({"id": "now", "at": time.time() * 1000, "app": "normal"})
        self.assertEqual([r["id"] for r in agent.load(agent.RUNS_F, [])], ["now", "new"])
