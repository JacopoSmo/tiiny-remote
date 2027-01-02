"""The agent's tests: parts/telemetry.py."""
import json
import os
import tempfile
import time
import unittest
from unittest import mock

from agent_fixture import agent, setup_app


class FaultsKept(unittest.TestCase):
    def test_kept_once_and_handed_out(self):
        d = tempfile.mkdtemp()
        with mock.patch.object(agent, "FAULTS_F", os.path.join(d, "f.jsonl")), mock.patch.dict(agent.FAULTS, {"rows": None}):
            at = agent.time.time() - 100
            agent.fault_keep(at, {"code": "backend_failure", "message": "The NPU backend failed."}, frozenset({"x/Sage"}))
            agent.fault_keep(at, {"code": "backend_failure", "message": "again"}, None)
            rows = agent.fault_rows()
            self.assertEqual(1, len(rows))
            self.assertEqual(("backend_failure", ["Sage"]), (rows[0]["code"], rows[0]["models"]))
            with mock.patch.dict(agent.TELEMETRY, {"rows": []}):
                self.assertEqual(1, len(agent.public_telemetry(1)["faults"]))


class Agent2911(unittest.TestCase):
    def test_telemetry_is_sampled_kept_and_thinned(self):
        status = {"devices": [{"util_percent": 37, "mem_used_mb": 12256, "mem_total_mb": 49024}], "cpu": {"total_percent": 9.34},
                  "memory": {"usage_percent": 23.2}, "occupants": []}
        agent.save(agent.CONFIG_F, {"apps": {"normal": {"tiiny": {"url": "http://127.0.0.1:9", "api_key": "k"}, "automations": []}}})
        agent.TELEMETRY.update(rows=[], pruned=time.time(), fails=0, pause=0)
        agent.TEMPS.update(state="ready", at=int(time.time()), now={"a": 61.5, "b": 70.25})
        try:
            with mock.patch.object(agent, "tiiny", lambda *a, **k: status), mock.patch.object(agent, "TELEMETRY_F", os.path.join(agent.DATA, "telemetry-test.jsonl")), \
                    mock.patch.object(agent, "running_ids", lambda max_age=0: {"a", "b"}):   # two loaded, none at work
                agent.telemetry_tick()
                row = agent.TELEMETRY["rows"][-1]
                self.assertEqual(row[1:], [70.2, 37.0, 25.0, 9.3, 23.2, 2, None])   # no watts on today's TiinyOS
                # The day the Tiiny fills its own temperature and power: both recorded, its temperature first (2.9.12).
                status["devices"][0].update(temp_c=64.0, power_w=18.44)
                agent.telemetry_tick()
                self.assertEqual(agent.TELEMETRY["rows"].pop()[1:], [64.0, 37.0, 25.0, 9.3, 23.2, 2, 18.4])
                del status["devices"][0]["temp_c"], status["devices"][0]["power_w"]
                with open(agent.TELEMETRY_F, encoding="utf-8") as f:
                    self.assertEqual(json.loads(f.read().split("\n")[0]), row)
                # Switched off in the app's setup: nothing is read.
                agent.save(agent.CONFIG_F, {"apps": {"normal": {"tiiny": {"url": "http://127.0.0.1:9", "api_key": "k"}, "telemetry": False, "automations": []}}})
                agent.telemetry_tick()
                self.assertEqual(len(agent.TELEMETRY["rows"]), 1)
            # Misses cost their own minutes only (2.9.12; an hour's rest after three before): the next answer is a row.
            agent.save(agent.CONFIG_F, {"apps": {"normal": {"tiiny": {"url": "http://127.0.0.1:9", "api_key": "k"}, "automations": []}}})

            def down(*a, **k):
                raise RuntimeError("off")
            # The line names the real time since the first miss (2.10.2), not three minutes for three misses 15 s apart.
            said, clock = [], [1_800_000_000.0]
            with mock.patch.object(agent, "tiiny", down), mock.patch.object(agent, "log", said.append), mock.patch.object(agent.time, "time", lambda: clock[0]):
                for _ in range(5):
                    agent.telemetry_tick()
                    clock[0] += 15
            self.assertEqual(len([x for x in said if x.startswith("Telemetry:")]), 1, said)
            self.assertIn("hasn't answered for 30 s", [x for x in said if x.startswith("Telemetry:")][0])
            self.assertEqual(len(agent.TELEMETRY["rows"]), 1)
            with mock.patch.object(agent, "tiiny", lambda *a, **k: status), mock.patch.object(agent, "TELEMETRY_F", os.path.join(agent.DATA, "telemetry-test.jsonl")):
                agent.telemetry_tick()
            self.assertEqual(len(agent.TELEMETRY["rows"]), 2)
            self.assertEqual(agent.TELEMETRY["fails"], 0)
            # A week is thinned to about 720 rows, and a stretch keeps its peak.
            now = int(time.time())
            agent.TELEMETRY["rows"] = [[now - 60 * (5000 - i), 50.0 + (40 if i == 2500 else 0), 1.0, 1.0, 1.0, 1.0, 1] for i in range(5000)]
            out = agent.public_telemetry(168)
            self.assertLessEqual(len(out["rows"]), 720)
            self.assertEqual(max(r[1] for r in out["rows"]), 90.0)
            self.assertEqual(len(agent.public_telemetry(1)["rows"]), 59)
        finally:
            agent.TELEMETRY.update(rows=None, pruned=0, fails=0, pause=0)
            agent.TEMPS.update(state="starting", at=0, now={})


class Agent2921TelemetryPace(unittest.TestCase):
    """2.9.21: the graph's rows have the pace of the readings: every 15 s while the NPU is busy, a minute otherwise."""

    def setUp(self):
        self.keep = (agent.telemetry_tick, agent.temp_pause, dict(agent.TELEMETRY))
        self.ticks = []
        agent.telemetry_tick = lambda: self.ticks.append(1)

    def tearDown(self):
        agent.telemetry_tick, agent.temp_pause = self.keep[0], self.keep[1]
        agent.TELEMETRY.clear()
        agent.TELEMETRY.update(self.keep[2])

    def test_idle_a_row_a_minute_whoever_asks(self):
        agent.temp_pause = lambda: agent.TEMP_EVERY_S
        agent.TELEMETRY["last"] = 0
        got = [agent.telemetry_round(now=1000.0 + t) for t in (0, 15, 30, 45, 54, 55, 60, 110, 115)]
        self.assertEqual(got, [True, False, False, False, False, True, False, True, False])
        self.assertEqual(len(self.ticks), 3)

    def test_busy_a_row_every_15_seconds(self):
        agent.temp_pause = lambda: agent.TEMP_BUSY_S
        agent.TELEMETRY["last"] = 0
        got = [agent.telemetry_round(now=2000.0 + t) for t in (0, 5, 10, 15, 16, 30, 45, 60)]
        self.assertEqual(got, [True, False, False, True, False, True, True, True])

    def test_a_status_just_read_is_used_and_the_tiiny_not_asked_again(self):
        """2.9.22: the watcher and the alerts hand their reading to the row of the same round."""
        agent.telemetry_tick = self.keep[0]
        status = {"devices": [{"util_percent": 80, "mem_used_mb": 100, "mem_total_mb": 1000}], "cpu": {"total_percent": 5}, "memory": {"usage_percent": 6}}
        asked = []

        def tiiny(path, *a, **k):
            asked.append(path)
            return status
        agent.save(agent.CONFIG_F, {"apps": {"normal": {"tiiny": {"url": "http://127.0.0.1:9", "api_key": "k"}, "automations": []}}})
        rows_before = agent.TELEMETRY.get("rows")
        agent.TELEMETRY.update(rows=[], pruned=time.time(), fails=0, last=0)
        agent.temp_pause = lambda: agent.TEMP_EVERY_S
        try:
            with mock.patch.object(agent, "tiiny", tiiny), mock.patch.object(agent, "TELEMETRY_F", os.path.join(agent.DATA, "telemetry-test2.jsonl")), \
                    mock.patch.object(agent, "running_ids", lambda max_age=0: {"a"}):
                self.assertTrue(agent.telemetry_round(now=5000.0, status=status))
                self.assertEqual(asked, [])
                self.assertEqual(agent.TELEMETRY["rows"][-1][2:4], [80.0, 10.0])
                self.assertTrue(agent.telemetry_round(now=5060.0))
                self.assertEqual(asked, ["/api/v1/npu/status"])
                # The watcher's reading counts for 5 s, and only for the Tiiny the telemetry asks.
                agent.WATCH_STATUS.update(app="normal", s=status, at=time.monotonic())
                self.assertIs(agent.watch_status_fresh(), status)
                agent.WATCH_STATUS.update(at=time.monotonic() - 6)
                self.assertIsNone(agent.watch_status_fresh())
                agent.WATCH_STATUS.update(app="other", at=time.monotonic())
                self.assertIsNone(agent.watch_status_fresh())
        finally:
            agent.TELEMETRY["rows"] = rows_before
            agent.WATCH_STATUS.update(app=None, s=None, at=0.0)

    def test_a_busy_hour_does_not_crowd_out_a_quiet_day(self):
        now = int(time.time())
        quiet = [[now - 86000 + 60 * i, 60.0, 0.0, 1.0, 1.0, 1.0, 1, None] for i in range(1370)]   # ~23 h, a row a minute
        busy = [[now - 3560 + 15 * i, 70.0 + (9 if i == 100 else 0), 100.0, 1.0, 1.0, 1.0, 1, None] for i in range(236)]
        keep = agent.TELEMETRY.get("rows")
        agent.TELEMETRY["rows"] = quiet + busy
        try:
            day = agent.public_telemetry(24)
            self.assertLessEqual(len(day["rows"]), 720)
            self.assertEqual((day["every_s"], day["fast_s"]), (120, 15))
            # The quiet day keeps a row per two minutes, the busy hour too, and the hour's peak is kept.
            before = [r for r in day["rows"] if r[0] < now - 3560]
            self.assertGreater(len(before), 650)
            self.assertEqual(max(r[1] for r in day["rows"]), 79.0)
            hour = agent.public_telemetry(1)
            self.assertEqual(len(hour["rows"]), 236)      # under 720: every row as it was read
            self.assertEqual(hour["every_s"], 60)
        finally:
            agent.TELEMETRY["rows"] = keep


class Agent2928(unittest.TestCase):
    def test_how_long_the_tiiny_did_not_answer(self):
        self.assertEqual([agent.span_words(x) for x in (45, 89, 90, 180, 3600, 7500)], ["45 s", "89 s", "2 min", "3 min", "1 h", "2 h 5 min"])


class Agent2929(unittest.TestCase):
    def test_memory_is_learnt_only_where_it_can_be_told_whose_it_is(self):
        setup_app()
        agent.save(agent.MEM_F, {})
        agent.MEM_IDLE.clear(); agent.MEM_NOW.clear(); agent.AT_WORK.clear()
        open_conn, closed = mock.Mock(sock=object()), mock.Mock(sock=None)
        agent.mem_learn(5830, 49024, 6, now=1000.0)                       # nothing at work: the reading to compare with
        agent.AT_WORK[open_conn] = "Qwen/Qwen-Image-2.1"
        agent.mem_learn(19354, 49024, 6, now=1060.0)                      # one model at work, as many loaded
        agent.mem_learn(18000, 49024, 6, now=1120.0)                      # lower later: the highest counts
        self.assertEqual(agent.mem_learnt(), {})                          # kept once the work is over
        open_conn.sock = None
        agent.mem_learn(5830, 49024, 6, now=1180.0)
        self.assertEqual(agent.mem_learnt()["Qwen/Qwen-Image-2.1"]["rise_mb"], 13524)
        # Two models at work, or another number of models loaded than at the idle reading: nothing kept.
        a, b = mock.Mock(sock=object()), mock.Mock(sock=object())
        agent.AT_WORK[a], agent.AT_WORK[b] = "Q/A", "Q/B"
        agent.mem_learn(30000, 49024, 6, now=1240.0)
        a.sock = b.sock = None
        agent.mem_learn(5830, 49024, 6, now=1300.0)
        c = mock.Mock(sock=object())
        agent.AT_WORK[c] = "Q/A"
        agent.mem_learn(30000, 49024, 7, now=1360.0)
        c.sock = None
        agent.mem_learn(5830, 49024, 7, now=1420.0)
        self.assertEqual(sorted(agent.mem_learnt()), ["Qwen/Qwen-Image-2.1"])
        self.assertNotIn(closed, agent.AT_WORK)

    def test_a_models_kept_figures_start_afresh_with_another_version(self):
        # 22 Dec 2026: Qwen-Image-2.1 was updated and made an image in 133 s where the version before took 205 s.
        setup_app()
        self.assertEqual(agent.versions_changed({"Q/Image": "20261101", "Q/Chat": "1"}, {"Q/Image": "20261222", "Q/Chat": "1", "Q/New": "5"}), ["Q/Image"])
        agent.save(agent.LOADS_F, {"Q/Image": [[1, 20.0]], "Q/Chat": [[1, 9.0]]})
        agent.save(agent.MEM_F, {"Q/Image": {"rises": [12000], "total": 49024}})
        agent.save(agent.VERSIONS_F, {"Q/Image": "20261101", "Q/Chat": "1"})
        listed = {"data": [{"id": "Q/Image", "version_label": "20261222"}, {"id": "Q/Chat", "version_label": "1"}]}
        with mock.patch.object(agent, "tiiny", lambda path, **k: listed), mock.patch.dict(agent.VERSIONS_SEEN, {"at": 0.0}):
            self.assertEqual(agent.versions_check(now=10_000.0), ["Q/Image"])
            self.assertEqual(agent.versions_check(now=10_060.0), [])  # asked every half hour, not every minute
        self.assertEqual(agent.load(agent.LOADS_F, {}), {"Q/Chat": [[1, 9.0]]})
        self.assertEqual(agent.load(agent.MEM_F, {}), {})
        self.assertEqual(agent.load(agent.VERSIONS_F, {})["Q/Image"], "20261222")

    def test_the_first_version_check_starts_everything_afresh_once(self):
        setup_app()
        for f in (agent.VERSIONS_F,):
            if os.path.exists(f):
                os.remove(f)
        agent.save(agent.LOADS_F, {"Q/Chat": [[1, 9.0]]})
        listed = {"data": [{"id": "Q/Chat", "version_label": "1"}]}
        with mock.patch.object(agent, "tiiny", lambda path, **k: listed), mock.patch.dict(agent.VERSIONS_SEEN, {"at": 0.0}):
            agent.versions_check(now=10_000.0)
        self.assertEqual(agent.load(agent.LOADS_F, None), {})
        self.assertEqual(agent.load(agent.VERSIONS_F, None), {"Q/Chat": "1"})
