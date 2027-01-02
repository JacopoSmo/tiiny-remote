"""The agent's tests: parts/translate.py."""
import unittest
from unittest import mock

from agent_fixture import agent, setup_app


class Agent2929(unittest.TestCase):
    def test_the_translate_test_runs_every_direction_and_the_grader_marks_them(self):
        setup_app()
        asked, loaded, sent = [], [], []

        def fake(model, system_text, user, max_tokens, timeout=600, seed=None, temperature=None):
            sent.append((seed, temperature))
            asked.append((model, system_text, user))
            if model == "Q/Judge":
                return '{"1": {"mark": 9, "why": "all facts there"}, "2": {"mark": 4, "why": "the idiom word for word"}}'
            return "" if False else f"<{user}>"
        spec = {"models": [{"id": "Q/Chat", "name": "Chat"}], "judge": {"id": "Q/Judge", "name": "Judge"}, "langs": ["German", "English"],
                "texts": {"German": [{"text": "Der Zug.", "key": "train"}, {"text": "Der Nagel.", "key": "exactly right"}],
                          "English": [{"text": "The train.", "key": "train"}, {"text": "The nail.", "key": "exactly right"}]},
                "systems": {"German": "Into German.", "English": "Into English."}, "grade_system": "You grade.", "grade_scale": "Marks 0 to 10 for {language}.", "seed": 20261210}
        with mock.patch.object(agent, "only_loaded", lambda j, ms, say: loaded.append(list(ms))), mock.patch.object(agent, "chat_once", fake), \
                mock.patch.object(agent, "partial_of", lambda j: {}), mock.patch.object(agent, "partial_keep", lambda j, d: None):
            res, said = agent.run_translate({"id": "j1", "spec": spec}, lambda m: None)
        self.assertEqual(said, "2 of 2 directions graded")
        self.assertEqual(loaded, [["Q/Chat"], ["Q/Judge"]])
        self.assertEqual(set(sent), {(20261210, 0)})  # the app's seed and temperature 0 with every request (2.9.38)
        r = res["results"][0]
        self.assertEqual((r["from"], r["to"], r["marks"], r["judge"]), ("German", "English", [9.0, 4.0], "Judge"))
        # The translations go out with the target's prompt; the grader sees the source, the key and the translation.
        self.assertEqual(asked[0], ("Q/Chat", "Into English.", "Der Zug."))
        graded = [a for a in asked if a[0] == "Q/Judge"][0][2]
        self.assertIn("Source language: German. Target language: English.", graded)
        self.assertIn("2. Source: Der Nagel.\n   Must get right: exactly right\n   Translation: <Der Nagel.>", graded)
        self.assertTrue(graded.endswith("Marks 0 to 10 for English."))

    def test_the_graders_own_translations_go_to_the_second_grader(self):
        setup_app()
        graded_by = []

        def fake(model, system_text, user, max_tokens, timeout=600, seed=None, temperature=None):
            if system_text == "You grade.":
                graded_by.append(model)
                return '{"1": 7}'
            return "x"
        spec = {"models": [{"id": "Q/Judge", "name": "Judge"}, {"id": "Q/Chat", "name": "Chat"}], "judge": {"id": "Q/Judge", "name": "Judge"},
                "judge2": {"id": "Q/Second", "name": "Second"}, "langs": ["German", "English"],
                "texts": {"German": [{"text": "a", "key": "k"}], "English": [{"text": "b", "key": "k"}]},
                "systems": {"German": "G", "English": "E"}, "grade_system": "You grade.", "grade_scale": "s"}
        with mock.patch.object(agent, "only_loaded", lambda j, ms, say: None), mock.patch.object(agent, "chat_once", fake), \
                mock.patch.object(agent, "partial_of", lambda j: {}), mock.patch.object(agent, "partial_keep", lambda j, d: None):
            res, _ = agent.run_translate({"id": "j1", "spec": spec}, lambda m: None)
        self.assertEqual(sorted(graded_by), ["Q/Judge", "Q/Judge", "Q/Second", "Q/Second"])
        self.assertEqual({(r["id"], r["judge"]) for r in res["results"]}, {("Q/Judge", "Second"), ("Q/Chat", "Judge")})

    def test_translate_marks_are_read_from_what_graders_write(self):
        self.assertEqual(agent.translate_marks('Here: {"1": {"mark": 8, "why": "fine"}, "2": {"mark": 11}}', 3), [(8.0, "fine"), (None, ""), (None, "")])
        self.assertEqual(agent.translate_marks('{"1": 6, "2": "3"}', 2), [(6.0, ""), (3.0, "")])
        # A cut answer (no closing brace) still gives the marks it holds.
        self.assertEqual(agent.translate_marks('{"1": {"mark": 10, "why": "good"}, "2": {"mark": 2, "why": "wro', 2)[0][0], 10.0)

    def test_an_item_without_a_mark_is_asked_again_by_itself(self):
        setup_app()
        asked = []

        def fake(model, system_text, user, max_tokens, timeout=600, seed=None, temperature=None):
            if system_text != "You grade.":
                return "x"
            asked.append(user)
            return '{"1": 9}' if "2. Source" in user else '{"1": 6}'   # the first answer forgets item 2
        spec = {"models": [{"id": "Q/Chat", "name": "Chat"}], "judge": {"id": "Q/Judge", "name": "Judge"}, "langs": ["German", "English"],
                "texts": {"German": [{"text": "a", "key": "k"}, {"text": "b", "key": "k"}], "English": [{"text": "c", "key": "k"}, {"text": "d", "key": "k"}]},
                "systems": {"German": "G", "English": "E"}, "grade_system": "You grade.", "grade_scale": "s"}
        with mock.patch.object(agent, "only_loaded", lambda j, ms, say: None), mock.patch.object(agent, "chat_once", fake), \
                mock.patch.object(agent, "partial_of", lambda j: {}), mock.patch.object(agent, "partial_keep", lambda j, d: None):
            res, _ = agent.run_translate({"id": "j1", "spec": spec}, lambda m: None)
        self.assertEqual([r["marks"] for r in res["results"]], [[9.0, 6.0], [9.0, 6.0]])
        self.assertEqual(len(asked), 4)   # per direction: all items once, then the one without a mark
