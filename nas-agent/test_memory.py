"""The agent's tests: parts/memory.py."""
import unittest
from unittest import mock

from agent_fixture import agent, setup_app


class Agent2929(unittest.TestCase):
    def test_memory_test_reads_empty_loaded_at_work_and_after(self):
        # 2.9.31. The figures are the Tiiny's of 21 Dec 2026: 5,830 MB with the small models (here: the empty NPU),
        # unchanged after Qwen-Image-2.1 loaded, 18.9 GB (19,354 MB) while it made an image.
        setup_app()
        # 2.9.36: after the load the figure is read once more, and stands when the two agree.
        readings = iter([(5830.0, 49024.0)] * 3 + [(19354.0, 49024.0), (19354.0, 49024.0), (19354.0, 49024.0)])
        loaded = []
        with mock.patch.object(agent, "only_loaded", lambda j, ms, say: loaded.append(list(ms))), \
                mock.patch.object(agent, "npu_mem_why", lambda: (next(readings, (19354.0, 49024.0)), "")), \
                mock.patch.object(agent, "MEM_SETTLE_S", 0), \
                mock.patch.object(agent, "call", lambda *a, **k: (200, b"{}")):
            r = agent.mem_model("j", {"id": "Qwen/Qwen-Image-2.1", "request": {"path": "/v1/images/generations", "body": {"model": "Qwen/Qwen-Image-2.1"}}}, lambda m: None)
        self.assertEqual(loaded, [[], ["Qwen/Qwen-Image-2.1"]])  # everything off first, then the model alone
        self.assertEqual((r["base"], r["total"], r["loaded"], r["work"], r["work2"], r["after"]), (5830.0, 49024.0, 5830.0, 19354.0, 19354.0, 19354.0))

    def test_memory_test_keeps_the_loading_figures_when_the_request_is_refused(self):
        setup_app()
        with mock.patch.object(agent, "only_loaded", lambda j, ms, say: None), \
                mock.patch.object(agent, "npu_mem_why", lambda: ((26700.0, 49024.0), "")), mock.patch.object(agent, "MEM_SETTLE_S", 0), \
                mock.patch.object(agent, "call", lambda *a, **k: (422, b'{"error":"voice is required"}')):
            r = agent.mem_model("j", {"id": "Q/Tts", "request": {"path": "/v1/audio/speech", "body": {}}}, lambda m: None)
        self.assertEqual(r["loaded"], 26700.0)
        self.assertIn("HTTP 422", r["refused"])
        self.assertNotIn("work", r)
        # A kind with no small request: loaded only, nothing asked.
        with mock.patch.object(agent, "only_loaded", lambda j, ms, say: None), \
                mock.patch.object(agent, "npu_mem_why", lambda: ((26700.0, 49024.0), "")), mock.patch.object(agent, "MEM_SETTLE_S", 0), \
                mock.patch.object(agent, "call", side_effect=AssertionError("nothing is asked")):
            r = agent.mem_model("j", {"id": "Q/Video"}, lambda m: None)
        self.assertNotIn("after", r)

    def test_reuse_check_asks_twice_with_the_same_beginning(self):
        setup_app()
        asked = []

        def fake(jid, model, messages, temp, think, **k):
            asked.append(messages[0]["content"])
            return ({"secs": 41.0, "prompt": 5013, "cached": 0} if len(asked) == 1 else {"secs": 6.0, "prompt": 5015, "cached": 4980}), ""
        with mock.patch.object(agent, "only_loaded", lambda j, ms, say: None), mock.patch.object(agent, "temp_ask", fake), \
                mock.patch.object(agent, "partial_of", lambda j: {}), mock.patch.object(agent, "partial_keep", lambda j, d: None):
            res, said = agent.run_reuse({"id": "j1", "spec": {"models": [{"id": "Q/Chat", "name": "Chat"}], "filler": "Note 1.", "q1": "One?", "q2": "Two?"}}, lambda m: None)
        r = res["results"][0]
        self.assertEqual((r["prompt"], r["cached"], r["cold_s"], r["warm_s"]), (5015, 4980, 41.0, 6.0))
        self.assertEqual(said, "1 of 1 models checked")
        head = asked[0][:asked[0].index("One?")]
        self.assertTrue(asked[1].startswith(head) and asked[1].endswith("Two?") and head.startswith("Run j1-0-"))

    def test_the_memory_test_goes_on_without_the_empty_reading(self):
        # 22 Dec 2026 12:41: no model loaded, and the Tiiny's status listed no NPU for 30 s; d3-lite was never loaded.
        # Now the model is loaded and read; the figures are the Tiiny's with d3-lite alone (5.1 of 47.9 GB, 21 Dec).
        setup_app()
        readings = iter([None, (5222.0, 49024.0)])
        loaded = []
        with mock.patch.object(agent, "only_loaded", lambda j, ms, say: loaded.append(list(ms))), \
                mock.patch.object(agent, "npu_mem_why", lambda: (next(readings, (5222.0, 49024.0)), "")), \
                mock.patch.object(agent, "MEM_SETTLE_S", 0):
            r = agent.mem_model("j", {"id": "vllm-sr/d3-lite"}, lambda m: None)
        self.assertEqual(loaded, [[], ["vllm-sr/d3-lite"]])
        self.assertEqual((r["base"], r["no_base"], r["loaded"], r["total"]), (0.0, True, 5222.0, 49024.0))

    def test_the_reading_after_a_load_is_taken_once_it_stands(self):
        # 7,578 MB is the 7.4 GB Qwen-Image-2.1 showed while it began its first image (22 Dec 2026, 13:36:54).
        setup_app()

        def steady(first, more):
            it = iter(more)
            with mock.patch.object(agent, "npu_mem", lambda: next(it, None)), mock.patch.object(agent.time, "sleep"), mock.patch.object(agent, "check_stop"):
                return agent.mem_steady("j", first)
        # 2.9.36: two readings that agree stand at once. Qwen-Image-2.1 reads 0.0 GB loaded and idle (22 Dec, 14:20).
        self.assertEqual(steady(0.0, [(0.0, 49024.0), (7578.0, 49024.0)]), 0.0)
        self.assertEqual(steady(1000.0, [(3174.0, 49024.0), (3482.0, 49024.0), (3482.0, 49024.0), (9.0, 49024.0)]), 3482.0)  # still moving: read on
        self.assertEqual(steady(3174.0, [(3200.0, 49024.0), (9999.0, 49024.0)]), 3200.0)  # within 64 MB is the same figure
        self.assertEqual(steady(3174.0, []), 3174.0)                       # no more figures: the first
        self.assertEqual(steady(0.0, [(float(i * 1000), 49024.0) for i in range(1, 30)]), 10000.0)  # never standing: the tenth

    def test_a_missing_memory_figure_says_why(self):
        # 22 Dec 2026: "The Tiiny doesn't report its NPU memory" eight times, and nothing said what it had answered.
        setup_app()
        with mock.patch.object(agent, "tiiny", return_value={"devices": [{"mem_used_mb": 6769, "mem_total_mb": 49024, "sn": "x"}]}):
            self.assertEqual(agent.npu_mem_why(), ((6769.0, 49024.0), ""))
        with mock.patch.object(agent, "tiiny", return_value={"devices": [], "npu": {}, "cpu": {}}):
            self.assertEqual(agent.npu_mem_why(), (None, "no device in the answer; it holds: cpu, devices, npu"))
        with mock.patch.object(agent, "tiiny", return_value={"devices": [{"mem_used_mb": None, "mem_total_mb": 49024, "sn": "secret"}]}):
            m, why = agent.npu_mem_why()
            self.assertEqual((m, why), (None, "mem_used_mb is None, mem_total_mb is 49024"))
        with mock.patch.object(agent, "tiiny", side_effect=TimeoutError("timed out")):
            self.assertEqual(agent.npu_mem_why(), (None, "TimeoutError: timed out"))
        # The first reading is asked again: two empty answers, then the figure.
        answers = [{"devices": []}, {"devices": []}, {"devices": [{"mem_used_mb": 100, "mem_total_mb": 49024}]}]
        with mock.patch.object(agent, "tiiny", side_effect=answers), mock.patch.object(agent.time, "sleep"), mock.patch.object(agent, "check_stop"):
            self.assertEqual(agent.npu_mem_first("j"), (100.0, 49024.0))
        with mock.patch.object(agent, "tiiny", return_value={"devices": []}), mock.patch.object(agent, "MEM_FIRST_WAIT_S", 0), mock.patch.object(agent, "check_stop"):
            with self.assertRaises(RuntimeError) as e:
                agent.npu_mem_first("j")
            self.assertIn("gave no figure for its NPU memory in 0 s (no device in the answer; it holds: devices)", str(e.exception))
