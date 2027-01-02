"""The agent's tests: parts/speed.py."""
import os
import threading
import time
import unittest

from agent_fixture import agent, FakeTiiny, TEXTS, setup_app, job, finished


class SpeedTest(unittest.TestCase):
    def test_pair_end_to_end(self):
        setup_app()
        j = job("speed", {"runs": 2, "texts": TEXTS, "pairs": [{"big": {"id": "Q/Big", "name": "Big"}, "small": {"id": "Q/Small", "name": "Small"}}]})
        agent.run_job(j)
        done = finished(j["id"])
        self.assertEqual(done["status"], "done", done.get("summary"))
        res = agent.load(os.path.join(agent.JOBS_DIR, j["id"], "result.json"), {})
        raw = res["raws"][0]
        self.assertEqual(len(raw["runs"]), 2)
        self.assertEqual(set(raw["runs"][0]), {"big_alone", "big_code", "small_alone", "big_both", "small_both", "help1", "help2", "small_job", "big_job"})
        self.assertEqual(raw["runs"][0]["big_alone"]["tokens"], 300)
        self.assertEqual({c["model"] for c in raw["prefix"]}, {"Big", "Small"})
        # The models loaded before are back, the test's own unloaded.
        self.assertEqual(FakeTiiny.running, {"Q/Embed"})
        # Thinking off as the app does it: a switchable model gets the switch, one that can't think nothing.
        big = next(b for b in FakeTiiny.chat_bodies if b["model"] == "Q/Big" and not b.get("stream"))
        self.assertEqual(big.get("chat_template_kwargs"), {"enable_thinking": False})

    def test_a_500_is_tried_again(self):
        setup_app()
        FakeTiiny.running.add("Q/Big")
        FakeTiiny.fail_next = 1
        agent.call  # noqa: B018
        t0 = time.monotonic()
        orig = agent.time.sleep
        agent.time.sleep = lambda s: None
        try:
            out = agent.speed_one("x", "Q/Big", "story")
        finally:
            agent.time.sleep = orig
        self.assertEqual(out["tokens"], 300)
        self.assertLess(time.monotonic() - t0, 5)

    def test_stop_now(self):
        setup_app()
        FakeTiiny.slow = 0.5
        j = job("speed", {"runs": 5, "texts": TEXTS, "pairs": [{"big": {"id": "Q/Big", "name": "Big"}, "small": {"id": "Q/Small", "name": "Small"}}]})
        t = threading.Thread(target=agent.run_job, args=(j,))
        t.start()
        time.sleep(1.5)
        agent.stop_job(j["id"], True)
        t.join(30)
        self.assertFalse(t.is_alive())
        self.assertEqual(finished(j["id"])["status"], "stopped")
