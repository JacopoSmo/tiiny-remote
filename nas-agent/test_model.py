"""The agent's tests: parts/model.py."""
import time
import unittest
from unittest import mock

from agent_fixture import agent, setup_app


class PickRoom(unittest.TestCase):
    """2.9.19, as the app 5.8.65: the one room order. With the shares of 18 Dec 2026 10:05 from the app's log."""
    shares = {"R/Daisy": 56.0, "O/MOSS": 0.0, "k/Omni": 2.0, "P/PP-OCR": 1.0, "n/Parakeet": 5.0, "Q/Emb": 1.0, "Q/Rer": 2.0,
              "Q/Helper": 24.0, "vllm-sr/d3-lite": 7.0}
    who = dict(helper="Q/Helper", deciders={"vllm-sr/d3-lite"}, mains={"R/Daisy"})

    def test_the_helper_first_then_the_decision_model(self):
        self.assertEqual(["Q/Helper"], agent.room_order(self.shares, 6, **self.who))
        self.assertEqual(["Q/Helper", "vllm-sr/d3-lite"], agent.room_order(self.shares, 30, **self.who))
        self.assertEqual(["Q/Helper", "vllm-sr/d3-lite", "n/Parakeet"], agent.room_order(self.shares, 33, **self.who))

    def test_without_a_helper_the_decision_model_after_the_small_ones(self):
        now = {k: v for k, v in self.shares.items() if k != "Q/Helper"}
        who = dict(self.who, helper="")
        self.assertEqual(["n/Parakeet"], agent.room_order(now, 5, **who))
        self.assertNotIn("vllm-sr/d3-lite", agent.room_order(now, 11, **who))
        self.assertIn("vllm-sr/d3-lite", agent.room_order(now, 13, **who))

    def test_the_decision_model_never_goes_while_a_smaller_helper_stays(self):
        # 2.9.27: a helper smaller than d3-lite (7 %). Needing 7, smallest-first kept the helper and sent d3-lite out.
        shares = {"R/Daisy": 56.0, "Q/Tiny": 5.0, "vllm-sr/d3-lite": 7.0, "n/Parakeet": 5.0}
        who = dict(helper="Q/Tiny", deciders={"vllm-sr/d3-lite"}, mains={"R/Daisy"})
        self.assertEqual(["Q/Tiny"], agent.room_order(shares, 5, **who))
        self.assertEqual(["Q/Tiny", "vllm-sr/d3-lite"], agent.room_order(shares, 7, **who))
        # The helper may stay when no decision model goes: the main model alone frees enough.
        self.assertEqual(["R/Daisy"], agent.room_order(shares, 56, **who))

    def test_the_main_model_last_and_then_without_the_small_ones(self):
        self.assertEqual(["Q/Helper", "R/Daisy"], agent.room_order(self.shares, 60, **self.who))
        self.assertEqual([], agent.room_order(self.shares, 120, **self.who))
        self.assertEqual([], agent.room_order(self.shares, 0, **self.who))

    def test_what_the_job_needs_only_when_nothing_else_is_enough(self):
        self.assertEqual(["Q/Helper"], agent.room_order(self.shares, 6, stay={"R/Daisy"}, **self.who))
        self.assertNotIn("R/Daisy", agent.room_order(self.shares, 42, stay={"R/Daisy"}, **self.who))
        self.assertIn("R/Daisy", agent.room_order(self.shares, 45, stay={"R/Daisy"}, **self.who))

    def test_loaded_back_small_ones_largest_first_then_main_then_helper(self):
        ids = ["Q/Helper", "Q/Emb", "R/Daisy", "vllm-sr/d3-lite", "n/Parakeet", "x/Unknown"]
        role = ("Q/Helper", {"vllm-sr/d3-lite"}, {"R/Daisy"})
        self.assertEqual(["vllm-sr/d3-lite", "n/Parakeet", "Q/Emb", "x/Unknown", "R/Daisy", "Q/Helper"], agent.back_order(ids, self.shares, role))

    def test_roles_from_the_app_and_the_tiiny(self):
        listed = {"data": [{"id": "R/Daisy", "type": "Image-Text-to-Text"}, {"id": "Q/Helper", "type": "Text Generation"},
                           {"id": "vllm-sr/d3-lite", "type": "Text Generation"}, {"id": "n/Parakeet", "type": "Automatic Speech Recognition"}]}
        cfg = {"normal": {"keep": {"helper": "Q/Helper", "ids": ["Q/Helper"], "prefixes": ["vllm-sr/d3"]}}}
        with mock.patch.object(agent, "configs", return_value=cfg), mock.patch.object(agent, "tiiny", return_value=listed), \
                mock.patch.object(agent, "running_ids", return_value={"vllm-sr/d3-lite", "R/Daisy", "Q/Helper"}):
            self.assertEqual({"Q/Helper", "vllm-sr/d3-lite"}, agent.keep_ids())
            self.assertEqual(("Q/Helper", {"vllm-sr/d3-lite"}, {"R/Daisy"}), agent.roles())
        # An app before 5.8.65 names no helper: it counts with the decision models; a Tiiny that names no kinds: by share.
        old = {"normal": {"keep": {"ids": ["Q/Helper"], "prefixes": []}}}
        with mock.patch.object(agent, "configs", return_value=old), mock.patch.object(agent, "tiiny", return_value={"data": [{"id": "R/Daisy"}]}), \
                mock.patch.object(agent, "running_ids", return_value=set()):
            self.assertEqual(("", {"Q/Helper"}, {"R/Daisy"}), agent.roles({"R/Daisy": 56.0, "Q/Helper": 24.0, "n/Parakeet": 5.0}))


class Agent2925FirstToGo(unittest.TestCase):
    """A load that hung costs one other model: the first in the one room order (2.9.25), not the biggest. The shares
    are those the Tiiny registered on 19 Dec 2026."""
    SHARES = {"DaisyRose-27B-Turbo": 56.0, "Qwen3.5-9B-Turbo": 24.0, "Parakeet-TDT-0.6B-V3": 5.0, "PP-OCRv6-Medium": 1.0}

    def test_the_helper_goes_first_not_the_biggest(self):
        role = ("Qwen3.5-9B-Turbo", frozenset(), frozenset({"DaisyRose-27B-Turbo"}))
        self.assertEqual("Qwen3.5-9B-Turbo", agent.first_to_go("d3-lite", dict(self.SHARES), role))

    def test_without_a_helper_a_model_of_a_few_percent_is_passed_over(self):
        # Parakeet (5%) comes first in the room order, but frees too little for a load that hung: the main model goes.
        role = ("", frozenset(), frozenset({"DaisyRose-27B-Turbo"}))
        shares = {k: v for k, v in self.SHARES.items() if k != "Qwen3.5-9B-Turbo"}
        self.assertEqual("DaisyRose-27B-Turbo", agent.first_to_go("d3-lite", shares, role))

    def test_only_small_models_loaded(self):
        role = ("", frozenset(), frozenset())
        self.assertEqual("Parakeet-TDT-0.6B-V3", agent.first_to_go("d3-lite", {"Parakeet-TDT-0.6B-V3": 5.0, "PP-OCRv6-Medium": 1.0, "MOSS": 0.0}, role))

    def test_nothing_else_loaded(self):
        self.assertIsNone(agent.first_to_go("d3-lite", {}, ("", frozenset(), frozenset())))


class Agent2910(unittest.TestCase):
    def ready(self, ids):
        """These models loaded and ready, nothing else listed."""
        return mock.patch.multiple(agent, ready_ids=lambda: set(ids), listed_ids=lambda: set(ids))

    def test_no_model_chosen_never_picks_a_speech_model(self):
        listed = {"data": [{"id": "nvidia/parakeet-tdt", "type": "ASR"}, {"id": "Q/Chat-9B", "type": "Text Generation"},
                           {"id": "Odd/Name-voice-chat", "type": "Text Generation"}, {"id": "vllm-sr/d3-lite", "type": "Text Generation"}]}
        chat = {"data": [{"id": "nvidia/parakeet-tdt"}, {"id": "vllm-sr/d3-lite"}, {"id": "Odd/Name-voice-chat"}, {"id": "Q/Chat-9B"}]}
        tiiny = lambda path, **k: listed if path == "/api/v1/models/" else chat  # noqa: E731
        with mock.patch.object(agent, "tiiny", tiiny), self.ready({"nvidia/parakeet-tdt", "Q/Chat-9B"}):
            self.assertEqual(agent.pick_model({}, time.time()), "Q/Chat-9B")
        # A chat model by the Tiiny's list is one, whatever its name; the decision model never is.
        with mock.patch.object(agent, "tiiny", tiiny), self.ready({"vllm-sr/d3-lite", "Odd/Name-voice-chat"}):
            self.assertEqual(agent.pick_model({}, time.time()), "Odd/Name-voice-chat")
        # Only the speech model is loaded: said, not tried.
        with mock.patch.object(agent, "tiiny", tiiny), self.ready({"nvidia/parakeet-tdt"}):
            with self.assertRaises(RuntimeError):
                agent.pick_model({}, time.time())
        # The Tiiny's list can't be read: by the name, as before.
        def no_list(path, **k):
            if path == "/api/v1/models/":
                raise OSError("down")
            return chat
        with mock.patch.object(agent, "tiiny", no_list), self.ready({"nvidia/parakeet-tdt", "Q/Chat-9B"}):
            self.assertEqual(agent.pick_model({}, time.time()), "Q/Chat-9B")


class Agent2917(unittest.TestCase):
    """2.9.17: "May unload other models" on the NAS, the agent's name on image and video requests, an NPU-only
    restart said as that, and a short limit for connecting to the Tiiny."""

    PLAN_FULL = {"unload_required": True, "npu_required": 56, "npu_available": 1}

    def test_an_automation_that_may_not_unload_says_which_switch(self):
        with mock.patch.object(agent, "running_ids", return_value={"Q/Small"}), \
                mock.patch.object(agent, "tiiny", lambda path, *a, **k: self.PLAN_FULL), \
                mock.patch.object(agent, "make_room") as room:
            with self.assertRaises(RuntimeError) as e:
                agent.pick_model({"model": "Q/Big"}, time.time())
            self.assertIn('its switch "May unload other models" is off', str(e.exception))
            room.assert_not_called()

    def test_an_automation_that_may_unload_makes_room(self):
        with mock.patch.object(agent, "running_ids", return_value={"Q/Small"}), \
                mock.patch.object(agent, "tiiny", lambda path, *a, **k: self.PLAN_FULL), \
                mock.patch.object(agent, "tiiny_in_use", return_value=False), \
                mock.patch.object(agent, "log", lambda *_: None), \
                mock.patch.object(agent, "make_room") as room:
            self.assertEqual(agent.pick_model({"model": "Q/Big", "may_unload": True, "name": "News"}, time.time()), "Q/Big")
            self.assertEqual(room.call_args[0][:2], (None, "Q/Big"))

    def test_nothing_is_unloaded_while_the_tiiny_is_in_use(self):
        with mock.patch.object(agent, "running_ids", return_value={"Q/Small"}), \
                mock.patch.object(agent, "tiiny", lambda path, *a, **k: self.PLAN_FULL), \
                mock.patch.object(agent, "tiiny_in_use", return_value=True), \
                mock.patch.object(agent, "make_room") as room:
            with self.assertRaises(RuntimeError) as e:
                agent.pick_model({"model": "Q/Big", "may_unload": True}, time.time())
            self.assertIn("in use right now", str(e.exception))
            room.assert_not_called()

    def test_what_made_room_is_loaded_back(self):
        before = {"Q/Small", "Q/Mid"}
        with mock.patch.object(agent, "log", lambda *_: None), mock.patch.object(agent, "load_back") as back:
            # Something of before is missing: it comes back (and the automation's own model goes, as load_back does).
            with mock.patch.object(agent, "running_ids", return_value={"Q/Small", "Q/Big"}):
                agent.put_back_after({"name": "News"}, before)
            self.assertEqual(back.call_args[0][0], ["Q/Mid", "Q/Small"])
            back.reset_mock()
            # Loaded into free room: nothing is touched, the model stays as it always did.
            with mock.patch.object(agent, "running_ids", return_value={"Q/Small", "Q/Mid", "Q/Big"}):
                agent.put_back_after({"name": "News"}, before)
            # An automation without the switch: nothing was noted, nothing is done.
            agent.put_back_after({"name": "News"}, None)
            back.assert_not_called()


class Agent2928(unittest.TestCase):
    """2.9.28: "Only SearXNG" for every search; a time that isn't one; fits learnt from dropped loads; low priority."""

    def test_fits_learnt_rules(self):
        # 19 Dec 2026: d3-lite's start failed three times with 6.4 GB of NPU memory free.
        self.assertEqual(agent.fits_after_fail(None, 6.4), 6.4)
        self.assertEqual(agent.fits_after_fail(6.4, 5.3), 6.4)
        self.assertTrue(agent.fits_room_first(6.4, 6.4))
        self.assertTrue(agent.fits_room_first(6.4, 5.3))
        self.assertFalse(agent.fits_room_first(6.4, 9.5))
        self.assertFalse(agent.fits_room_first(None, 5.3))
        self.assertFalse(agent.fits_room_first(6.4, None))
        self.assertIsNone(agent.fits_after_load(6.4, 6.0))
        self.assertEqual(agent.fits_after_load(6.4, 9.5), 6.4)

    def _load(self, free, hung=None):
        """make_room for d3-lite with [free] GB free; [hung]: the first wait raises it. Returns the paths posted."""
        posted = []

        def fake_json(method, path, body=None, timeout=600):
            if path.endswith("/unload_candidate"):
                return 200, {"unload_required": False, "npu_available": 20, "npu_required": 7}
            posted.append(path)
            return 200, {}

        def fake_call(method, path, body=None, timeout=600):
            posted.append(path)
            return 200, b"{}"
        waits = [hung] if hung else []
        left = {"H/helper": 1}  # still listed once after its unload, as the Tiiny may

        def fake_running(max_age=0):
            if any(p.endswith("H%2Fhelper/stop") for p in posted) and "H/helper" in left:
                left["H/helper"] -= 1
                if left["H/helper"] < 0:
                    del left["H/helper"]
                    posted.append("the helper is out")
            return set(left)

        def fake_wait(jid, model, limit=0):
            if waits and waits[0]:
                e, waits[0] = waits[0], None
                raise e
        said = []
        with mock.patch.object(agent, "running_ids", fake_running), mock.patch.object(agent, "call_json", fake_json), \
                mock.patch.object(agent.time, "sleep"), mock.patch.object(agent, "log", said.append), \
                mock.patch.object(agent, "call", fake_call), mock.patch.object(agent, "wait_loaded", fake_wait), \
                mock.patch.object(agent, "npu_free_gb", return_value=free), mock.patch.object(agent, "first_to_go", return_value="H/helper"):
            agent.make_room("j1", "vllm-sr/d3-lite", lambda *_: None)
        self.said = said
        return posted

    def test_a_dropped_load_is_learnt_and_room_is_made_first_next_time(self):
        setup_app()
        agent.save(agent.FITS_F, {})
        dropped = agent.LoadHung("d3-lite didn't load: the Tiiny dropped it from its list.")
        dropped.dropped = True
        first = self._load(6.4, dropped)
        self.assertEqual(agent.fits_get("vllm-sr/d3-lite"), 6.4)
        # That time: load, then (the load hung) both stopped and loaded again.
        self.assertTrue(first[0].endswith("/launch"))
        # Said as it was (2.10.2), and loaded again only once the helper has left the list.
        self.assertIn("was dropped by the Tiiny while loading beside the others", " ".join(self.said))
        self.assertTrue(first[-3].endswith("H%2Fhelper/stop"), first)
        self.assertEqual(first[-2], "the helper is out")
        self.assertTrue(first[-1].endswith("/launch"))
        # Next time with 5.3 GB free: the helper goes before the load is tried.
        second = self._load(5.3)
        self.assertTrue(second[0].endswith("H%2Fhelper/stop"))
        self.assertEqual(second[1], "the helper is out")
        self.assertTrue(second[2].endswith("/launch"))
        self.assertEqual(agent.fits_get("vllm-sr/d3-lite"), 6.4)  # a start after making room says nothing about 6.4
        # With 9.5 GB free: loaded straight away, the entry stays.
        third = self._load(9.5)
        self.assertTrue(third[0].endswith("/launch"))
        self.assertEqual(agent.fits_get("vllm-sr/d3-lite"), 6.4)

    def test_a_start_that_works_at_that_level_clears_it(self):
        setup_app()
        agent.save(agent.FITS_F, {"normal": {"vllm-sr/d3-lite": 6.4}})
        agent.fits_set("vllm-sr/d3-lite", agent.fits_after_load(agent.fits_get("vllm-sr/d3-lite"), 6.0))
        self.assertIsNone(agent.fits_get("vllm-sr/d3-lite"))

    def test_a_load_that_only_hung_is_not_learnt(self):
        setup_app()
        agent.save(agent.FITS_F, {})
        self._load(6.4, agent.LoadHung("d3-lite didn't finish loading."))
        self.assertIsNone(agent.fits_get("vllm-sr/d3-lite"))
        self.assertIn(f"didn't finish loading in {agent.LOAD_PATIENCE_S // 60} min beside", " ".join(self.said))

    def test_an_automation_waits_for_a_model_that_is_loading(self):
        """2.10.2: one that had only begun to load was taken for loaded, and the first question met "not loaded"."""
        progress = [40, 70, 100]
        posted = []

        def fake(path, body=None, **k):
            if path == "/api/v1/models/running":
                p = progress[0] if len(progress) == 1 else progress.pop(0)
                return {"instances": {"running": [{"model_id": "Q/Big", "status": "running" if p == 100 else "loading", "progress": p}]}}
            if path in ("/api/v1/models/", "/v1/models"):
                return {"data": [{"id": "Q/Big", "type": "Text Generation"}]}
            posted.append(path)
            return {}
        with mock.patch.object(agent, "tiiny", fake), mock.patch.object(agent, "auto_sleep"):
            self.assertEqual(agent.pick_model({"model": "Q/Big", "load_model": False}, time.time()), "Q/Big")
            self.assertEqual(progress, [100])
            progress[:] = [10, 20, 30, 100]
            self.assertEqual(agent.pick_model({}, time.time()), "Q/Big")  # no model chosen: the one that is coming
            progress[:] = [10]
            with self.assertRaises(RuntimeError) as e:
                agent.pick_model({"model": "Q/Big"}, time.time() - agent.LOAD_WAIT_S)
            self.assertIn("didn't finish loading", str(e.exception))
        self.assertEqual(posted, [])  # no second load


class Agent2929(unittest.TestCase):
    def test_among_equals_the_quickest_to_load_again_makes_room(self):
        # 2.9.32. Three chat models at 48% (22 Dec 2026: Qwen4-35B-A3B, Sage-A1.5-Turbo, Huihui-Ornith…): by name before.
        shares = {"Qwen/Qwen4-35B-A3B": 48, "InternScience/Sage-A1.5-Turbo": 48, "huihui-ai/Huihui": 48, "RadixArk/DaisyRose-27B-Turbo": 56}
        mains = frozenset(shares)
        self.assertEqual(agent.room_order(shares, 40, mains=mains, reload={}), ["RadixArk/DaisyRose-27B-Turbo"])  # the largest first, as ever
        small = {k: v for k, v in shares.items() if v == 48}
        self.assertEqual(agent.room_order(small, 40, mains=mains, reload={}), ["InternScience/Sage-A1.5-Turbo"])  # nothing measured: by name
        self.assertEqual(agent.room_order(small, 40, mains=mains, reload={"Qwen/Qwen4-35B-A3B": 21.0, "InternScience/Sage-A1.5-Turbo": 29.0}),
                         ["Qwen/Qwen4-35B-A3B"])
        # One with no measured time comes after the measured ones.
        self.assertEqual(agent.room_order(small, 40, mains=mains, reload={"huihui-ai/Huihui": 40.0}), ["huihui-ai/Huihui"])
