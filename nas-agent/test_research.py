"""The agent's tests: parts/research.py."""
import json
import unittest
import urllib.parse
from unittest import mock

from agent_fixture import agent


class Hardening2912(unittest.TestCase):
    def test_a_made_up_address_cant_carry_words_along(self):
        self.assertIn("Only addresses", agent.lookup("read_page", {"url": "https://huggingface.co/x/y?note=secret"}, allowed=set()))
        self.assertIn("Only addresses", agent.lookup("read_page", {"url": "http://arxiv.org/abs/1"}, allowed=set()))


class Research(unittest.TestCase):
    """2.6.1: numbers from where they're reliable; the original's card for a fine-tune; "nothing found" said plainly."""

    CARD = "---\nlicense: mit\n---\n# X\nIntro: a great benchmark score.\n| Benchmark | X-27B |\n|---|---|\n| GPQA | 71.2 |\n| Params | 27B |\nLicense: apache"

    def fake_http(self, models, cards):
        def http(url, *a, **k):
            if "/api/models/" in url:
                mid = urllib.parse.unquote(url.split("/api/models/")[1])
                if mid not in models:
                    raise RuntimeError("404")
                return 200, "application/json", json.dumps(models[mid]).encode()
            mid = url.split("huggingface.co/")[1].split("/raw/")[0]
            if mid not in cards:
                raise RuntimeError("404")
            return 200, "text/plain", cards[mid].encode()
        return http

    def test_card_rows_and_the_original_for_a_turbo_fine_tune(self):
        models = {"N/Arete-27B": {"cardData": {"base_model": "Q/Qwen-27B"}}, "Q/Qwen-27B": {"cardData": {}}}
        with mock.patch.object(agent, "http", side_effect=self.fake_http(models, {"Q/Qwen-27B": self.CARD})), \
                mock.patch.object(agent, "search", side_effect=AssertionError("no search when the card has numbers")):
            t = agent.research([{"id": "N/Arete-27B-Turbo", "name": "Arete-27B-Turbo"}])
        self.assertIn("model card of Q/Qwen-27B (the model it was made from)", t)
        self.assertIn("Benchmark | X-27B / GPQA | 71.2", t)
        self.assertNotIn("License", t)
        self.assertNotIn("Params", t)
        self.assertNotIn("Intro", t)

    def test_tables_with_benchmarks_as_columns(self):
        card = "| Model | WER | SIM |\n|---|---|---|\n" + "".join(f"| Other{i} | {i}.1 | 0.6 |\n" for i in range(9)) + "| OmniVoice | 1.2 | 0.7 |\n| Note | n/a | n/a |"
        rows = agent.card_rows(card, agent.name_pattern("k2-fsa/OmniVoice"))
        self.assertEqual("Model | WER | SIM", rows[0])
        self.assertIn("OmniVoice | 1.2 | 0.7", rows)
        self.assertIn("Other5 | 5.1 | 0.6", rows)
        self.assertNotIn("Other6 | 6.1 | 0.6", rows)
        self.assertNotIn("Note | n/a | n/a", rows)

    def test_comparisons_name_a_candidate_and_a_number(self):
        hits = [("Board", "https://artificialanalysis.ai/x", "GLM-OCR ranks #1 on OmniDocBench with 94.6."),
                ("Blog", "https://someblog.example/x", "GLM-OCR scores 99 on OmniDocBench.")]
        page = "Unlimited-OCR scores 93.2 on OmniDocBench v1.5. Other text without names 12. Some-Other-Model has 80 on OmniDocBench."
        with mock.patch.object(agent, "search", return_value=(hits, "SearXNG")), \
                mock.patch.object(agent, "read_page", return_value=page):
            t = agent.compare([{"q": "OmniDocBench GLM-OCR", "names": ["GLM-OCR", "Unlimited-OCR"]}])
        self.assertIn("artificialanalysis.ai: GLM-OCR ranks #1 on OmniDocBench with 94.6.", t)
        self.assertIn("artificialanalysis.ai: Unlimited-OCR scores 93.2 on OmniDocBench v1.5.", t)
        self.assertNotIn("someblog", t)
        self.assertNotIn("Some-Other-Model", t)

    def test_results_as_data(self):
        info = {"cardData": {"model-index": [{"results": [{"dataset": {"name": "GPQA"}, "metrics": [{"type": "accuracy", "value": 61.234}]}]}]}}
        with mock.patch.object(agent, "http", side_effect=self.fake_http({"a/b": info}, {})):
            t = agent.research([{"id": "a/b"}])
        self.assertIn("results as data: GPQA 61.23", t)

    def test_sites_only_and_only_sentences_with_numbers(self):
        hits = [("Installer", "https://github.com/x/y", "Arete NVFP4"),
                ("AA", "https://artificialanalysis.ai/models/x", "")]
        page = "Arete 27B scores 61 on GPQA Diamond. Arete is nice. Other model scores 80 on GPQA."
        with mock.patch.object(agent, "http", side_effect=RuntimeError("404")), \
                mock.patch.object(agent, "search", return_value=(hits, "SearXNG")), \
                mock.patch.object(agent, "read_page", return_value=page) as rp:
            t = agent.research([{"id": "N/Arete-27B", "name": "Arete-27B"}])
        self.assertIn("artificialanalysis.ai: Arete 27B scores 61 on GPQA Diamond.", t)
        self.assertNotIn("github", t)
        self.assertNotIn("Other model", t)
        self.assertEqual(1, rp.call_count)

    def test_nothing_found_is_said(self):
        with mock.patch.object(agent, "http", side_effect=RuntimeError("404")), \
                mock.patch.object(agent, "search", return_value=([], "")):
            t = agent.research([{"id": "a/b"}])
        self.assertIn("no benchmark numbers found", t)

    def test_uncensored_models_are_looked_up_too(self):
        # 2.9.50: they were left out before; the app offers them to the reviewers now.
        with mock.patch.object(agent, "http", side_effect=RuntimeError("404")), \
                mock.patch.object(agent, "search", return_value=([], "")):
            t = agent.research([{"id": "h/Ornith-35B-abliterated-Turbo"}, {"id": "t/Qwen-heretic"}, {"id": "a/b"}])
        self.assertIn("abliterated", t)
        self.assertIn("heretic", t)
        self.assertIn("a/b:", t)

    def test_research_goes_before_the_question(self):
        seen = []
        def fake(jid, model, body, say, *a, **k):
            seen.append(body["messages"][1]["content"])
            return '{"recs": []}', 1
        spec = {"model": "m", "rounds": [{"prompt": "Q", "research": [{"id": "a/b"}], "research_head": "Web:"}]}
        with mock.patch.object(agent, "make_room"), mock.patch.object(agent, "chat_streamed_retry", side_effect=fake), \
                mock.patch.object(agent, "research", return_value="a/b:\n  found"), mock.patch.object(agent, "thinking_mode", return_value="switch"):
            agent.run_chat({"id": "j", "spec": spec}, lambda *_: None)
        self.assertEqual("Q\n\nWeb:\na/b:\n  found", seen[0])


class ResearchShare(unittest.TestCase):
    def test_each_model_gets_its_share(self):
        card = "| Benchmark | M |\n" + "| GPQA | 61 |\n" * 400
        with mock.patch.object(agent, "http", return_value=(200, "", json.dumps({"cardData": {}}).encode())), \
                mock.patch.object(agent, "hf_card", return_value=card):
            t = agent.research([{"id": f"a/M{i}"} for i in range(14)])
        for i in range(14):
            self.assertIn(f"a/M{i}:", t)
        self.assertLessEqual(len(t), agent.RESEARCH_PER_MODEL * 14 + 14)


class ReviewLookups(unittest.TestCase):
    """2.6.4: the review model looks things up mid-round, then answers; the lookups are capped."""

    def test_lookups_then_answer(self):
        replies = [
            ("", {"calls": {0: {"id": "a", "name": "web_search", "args": '{"query": "OmniDocBench GLM-OCR"}'}}}),
            ("", {"calls": {0: {"id": "b", "name": "model_card", "args": '{"id": "zai-org/GLM-OCR"}'}}}),
            ('{"recs": [{"task": "ocr", "id": "zai-org/GLM-OCR", "why": "OmniDocBench 94.6"}]}', {}),
        ]
        seen = []

        def fake(jid, model, body, say, timeout=1800, info=None):
            seen.append(body)
            text, inf = replies[len(seen) - 1]
            info.update(inf)
            return text, 1.0
        with mock.patch.object(agent, "chat_streamed_retry", side_effect=fake), \
                mock.patch.object(agent, "search", return_value=([("Board", "https://artificialanalysis.ai/x", "GLM-OCR 94.6")], "")), \
                mock.patch.object(agent, "research", return_value="zai-org/GLM-OCR:\n  its model card ..."), \
                mock.patch.object(agent, "check_stop"):
            t = agent.review_round("j", {"model": "m", "lookups": 5}, "q", ["GLM-OCR"], 0, lambda m: None)
        self.assertIn("zai-org/GLM-OCR", t)
        self.assertIn("tools", seen[0])
        tool_msgs = [m for m in seen[2]["messages"] if m["role"] == "tool"]
        self.assertEqual(["a", "b"], [m["tool_call_id"] for m in tool_msgs])
        self.assertIn("artificialanalysis.ai", tool_msgs[0]["content"])

    def test_lookups_are_capped(self):
        # 2.9.56: the tools stay in every request; a lookup asked for past the limit isn't carried out, and the model
        # is told. Here it asks three times (the limit is 2), then answers.
        call = {"calls": {0: {"id": "", "name": "web_search", "args": '{"query": "x"}'}}}
        n, searched, said = [], [], []

        def fake(jid, model, body, say, timeout=1800, info=None):
            n.append(json.loads(json.dumps(body)))
            if len(n) <= 3:
                info.update({"calls": {0: dict(call["calls"][0])}})
                return "", 1.0
            return '{"recs": []}', 1.0
        with mock.patch.object(agent, "chat_streamed_retry", side_effect=fake), \
                mock.patch.object(agent, "search", side_effect=lambda *a, **k: searched.append(a) or ([], "")), mock.patch.object(agent, "check_stop"), \
                mock.patch.object(agent, "log", said.append):
            t = agent.review_round("j", {"model": "m", "lookups": 2}, "q", [], 0, lambda m: None)
        # 2.10.1: the length of what was asked, never its words.
        self.assertIn("Chat job, round 1: lookup 1: web_search, 1 character", said)
        self.assertEqual('{"recs": []}', t)
        self.assertEqual(4, len(n))
        self.assertTrue(all("tools" in b for b in n))            # the prompt begins the same way every time
        self.assertEqual(2, len(searched))                       # the third call wasn't carried out
        last = n[3]["messages"]
        self.assertEqual("No more lookups in this round: answer now with the JSON only.", last[-1]["content"])
        self.assertEqual(1, sum(1 for m in last if m["content"] == "That was the last lookup. Now answer with the JSON only."))

    def test_a_round_without_lookups_offers_no_tools(self):
        n = []

        def fake(jid, model, body, say, timeout=1800, info=None):
            n.append(body)
            return '{"recs": []}', 1.0
        with mock.patch.object(agent, "chat_streamed_retry", side_effect=fake), mock.patch.object(agent, "check_stop"):
            self.assertEqual('{"recs": []}', agent.review_round("j", {"model": "m", "lookups": 0}, "q", [], 0, lambda m: None))
        self.assertNotIn("tools", n[0])


class OnSite(unittest.TestCase):
    def test_domains_and_paths(self):
        self.assertTrue(agent.on_site("https://www.artificialanalysis.ai/models/x", agent.BENCH_SITES))
        self.assertTrue(agent.on_site("https://huggingface.co/papers/2511.1", agent.BENCH_SITES))
        self.assertFalse(agent.on_site("https://huggingface.co/someone/model", agent.BENCH_SITES))
        self.assertFalse(agent.on_site("https://box.com/x", agent.NO_LOOKUP))
        self.assertTrue(agent.on_site("https://m.youtube.com/watch", agent.NO_LOOKUP))
        self.assertFalse(agent.on_site("https://upscale.com/x", agent.BENCH_SITES))

    def test_bad_ids_are_not_followed(self):
        with mock.patch.object(agent, "http", side_effect=AssertionError("no request for a bad id")):
            self.assertEqual([], agent.lineage("../../etc", {}))


class Hardening294(unittest.TestCase):
    def test_review_reads_only_found_pages(self):
        found = set()
        out = agent.lookup("read_page", {"url": "https://evil.example/?d=secret"}, (), found)
        self.assertIn("Only addresses", out)
