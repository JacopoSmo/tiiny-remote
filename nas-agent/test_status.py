"""The agent's tests: parts/status.py."""
import time
import unittest

from agent_fixture import agent


class Agent2923StatusRest(unittest.TestCase):
    """2.9.23: with nothing loaded and nothing running for 11 minutes, the status is asked once in 5 minutes."""

    URL = "http://127.0.0.1:9"

    def setUp(self):
        self.keep = (dict(agent.STATUS_REST), dict(agent.STATUS_ASKED), agent.TEMP_BUSY["until"], agent.CURRENT_JOB["id"])
        agent.STATUS_REST.clear()
        agent.STATUS_ASKED.clear()
        agent.TEMP_BUSY["until"] = 0.0
        agent.CURRENT_JOB["id"] = None

    def tearDown(self):
        for d, k in ((agent.STATUS_REST, self.keep[0]), (agent.STATUS_ASKED, self.keep[1])):
            d.clear()
            d.update(k)
        agent.TEMP_BUSY["until"], agent.CURRENT_JOB["id"] = self.keep[2], self.keep[3]

    def minutes(self, loaded, start, n):
        """The watcher's word once a minute; returns whether the Tiiny rests after each."""
        out = []
        for i in range(n):
            now = start + 60.0 * i
            agent.status_rest_note(self.URL, loaded, now)
            out.append(agent.status_rests(self.URL, now))
        return out

    def test_it_rests_only_after_eleven_idle_minutes(self):
        got = self.minutes(False, 10_000.0, 13)
        self.assertEqual(got, [False] * 11 + [True, True])

    def test_a_loaded_model_a_job_or_the_apps_work_ends_the_rest(self):
        self.minutes(False, 10_000.0, 13)
        agent.status_rest_note(self.URL, True, 10_780.0)
        self.assertFalse(agent.status_rests(self.URL, 10_780.0))
        self.assertEqual(self.minutes(False, 10_840.0, 2), [False, False])     # and the 11 minutes start again
        self.minutes(False, 20_000.0, 13)
        agent.CURRENT_JOB["id"] = "j1"
        self.assertFalse(agent.status_rests(self.URL, 20_720.0))
        agent.CURRENT_JOB["id"] = None
        self.minutes(False, 30_000.0, 13)
        agent.TEMP_BUSY["until"] = 30_800.0
        self.assertFalse(agent.status_rests(self.URL, 30_720.0))

    def test_not_knowing_counts_as_not_resting(self):
        self.assertFalse(agent.status_rests(self.URL, 5.0))                    # the watcher never said
        self.minutes(False, 10_000.0, 13)
        self.assertFalse(agent.status_rests(self.URL, 10_720.0 + 151))         # nor in the last 150 s

    def test_resting_the_status_is_due_once_in_five_minutes(self):
        self.minutes(False, 10_000.0, 13)
        agent.STATUS_ASKED[self.URL] = 10_720.0
        self.assertFalse(agent.status_due(self.URL, 10_721.0))
        agent.status_rest_note(self.URL, False, 10_900.0)
        self.assertFalse(agent.status_due(self.URL, 10_900.0))
        agent.status_rest_note(self.URL, False, 11_015.0)
        self.assertTrue(agent.status_due(self.URL, 11_015.0))
        # Not resting: always due.
        agent.status_rest_note(self.URL, True, 11_016.0)
        self.assertTrue(agent.status_due(self.URL, 11_016.0))

    def test_the_watcher_the_alerts_and_the_row_share_the_one_request(self):
        agent.save(agent.CONFIG_F, {"apps": {"normal": {"tiiny": {"url": self.URL, "api_key": "k"}, "automations": [],
                   "alerts": {"on": True, "heat": 75, "npu_above": 80, "npu_below": 5, "for_s": 30, "own": False}}}})
        asked = []
        status = {"devices": [{"util_percent": 0, "mem_used_mb": 1, "mem_total_mb": 10}], "cpu": {"total_percent": 1}, "memory": {"usage_percent": 1}, "occupants": []}

        def tiiny(path, *a, **k):
            asked.append(path)
            return status if path.endswith("/npu/status") else {"instances": {"running": []}}
        keep = (agent.tiiny, agent.hottest, dict(agent.TIINY_SEEN), dict(agent.TELEMETRY), agent.temp_pause, agent.telemetry_tick)
        agent.tiiny, agent.hottest, agent.temp_pause = tiiny, (lambda: 50.0), (lambda: agent.TEMP_EVERY_S)
        ticks = []
        agent.telemetry_tick = lambda status=None: ticks.append(status)
        try:
            now = time.time()
            agent.STATUS_REST[self.URL] = {"loaded": False, "seen": now, "since": now - 700}
            agent.STATUS_ASKED[self.URL] = now - 10
            agent.CTX.app = "normal"
            agent.tiiny_watch_tick()
            self.assertIsNone(agent.alert_tick())
            agent.TELEMETRY["last"] = 0
            self.assertFalse(agent.telemetry_round())
            self.assertEqual([p for p in asked if p.endswith("/npu/status")], [])           # asked 10 s ago: nobody asks
            agent.STATUS_ASKED[self.URL] = now - 400
            agent.tiiny_watch_tick()                                                         # the watcher asks…
            self.assertTrue(agent.telemetry_round(status=agent.watch_status_fresh()))        # …the row takes its reading…
            self.assertIsNone(agent.alert_tick())                                            # …and the alerts wait
            self.assertEqual(len([p for p in asked if p.endswith("/npu/status")]), 1)
            self.assertIs(ticks[-1], status)
        finally:
            agent.tiiny, agent.hottest, agent.temp_pause, agent.telemetry_tick = keep[0], keep[1], keep[4], keep[5]
            agent.TIINY_SEEN.clear()
            agent.TIINY_SEEN.update(keep[2])
            agent.TELEMETRY.clear()
            agent.TELEMETRY.update(keep[3])
            agent.WATCH_STATUS.update(app=None, s=None, at=0.0)
