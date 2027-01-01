"""Tiiny Remote NAS agent, part: Finding and reviewing models: sites, cards, comparisons, lookups.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

# Sites that compare models for a living: their findings come first (agent 2.5.14).
# Sites that measure models themselves (leaderboards, benchmark makers). Not GitHub, Reddit, YouTube or the sites that
# copy spec sheets: in the review of 2 Dec their hits were installers, other models' videos and empty spec pages.
BENCH_SITES = ("artificialanalysis.ai", "lmarena.ai", "livebench.ai", "llm-stats.com", "epoch.ai", "swebench.com",
               "aider.chat", "scale.com", "paperswithcode.com", "arxiv.org", "openlm.ai", "vellum.ai", "lmsys.org",
               "huggingface.co/spaces/open-llm-leaderboard", "huggingface.co/papers")
# Benchmark names only: a generic word ("score", "benchmark", "math") let a card's description through as a "finding".
BENCH_NAMES = re.compile(
    r"(?i)\b(?:mmlu(?:-pro|-redux)?|gpqa|livebench|aime\s?\d*|math-?500|swe-?bench|humaneval\+?|mbpp|livecodebench|ifeval|"
    r"arena[- ]?hard|elo|mt-?bench|bbh|hle|humanity.s last exam|tau2?-?bench|bfcl|aider|simpleqa|musr|"
    r"scicode|scienceagentbench|lab-?bench|chembench|"  # 2.9.50: the benchmarks of Scientific work (app 5.8.126)
    r"wer|cer|utmos|mos|fid|geneval|dpg(?:-bench)?|hpsv?\d|clip ?score|docvqa|chartqa|ocrbench|olmocr|omnidocbench|mmmu|"
    r"mathvista|ai2d|mteb|mmteb|rteb|beir|ndcg|seed-?tts|librispeech|fleurs|common ?voice|t2i|genai-?bench|vbench|"
    r"intelligence index|terminal-?bench|video-?mme|omniscience|songeval|songbench|mulan|sim|gedit|imgedit|rtfx|"
    r"cpcer|cpwer|diarization error rate|aishell|tokens?/s|tok/s)(?![a-z])")
NUMBER = re.compile(r"(?<![\w.])\d{1,3}(?:[.,]\d+)?\s?%?(?![\w.])")
# For comparisons (several models on one page) also arena.ai and Hugging Face's leaderboard spaces and cards.
COMPARE_SITES = BENCH_SITES + ("arena.ai", "huggingface.co", "opendatalab.com")

RESEARCH_PER_MODEL = 1500  # characters of findings per model


HF_ID = re.compile(r"[A-Za-z0-9][\w.-]*/[A-Za-z0-9][\w.-]*")


def on_site(url, sites):
    """Is [url] on one of [sites]? A plain domain matches itself and its subdomains ("x.com" isn't "box.com"); an entry
    with a path ("huggingface.co/papers") matches addresses starting with it."""
    u = urllib.parse.urlsplit(url)
    host = (u.hostname or "").lower().removeprefix("www.")
    return any((host + u.path).startswith(d) if "/" in d else host == d or host.endswith("." + d) for d in sites)


def hf_model(mid, memo):
    """A Hugging Face model's facts ({} if there's none of that name), each asked once per review."""
    if mid not in memo:
        try:
            _, _, raw = http(f"https://huggingface.co/api/models/{urllib.parse.quote(mid, safe='/')}", timeout=20)
            memo[mid] = json.loads(raw)
        except Exception:
            memo[mid] = {}
    return memo[mid]


def hf_card(mid, memo):
    """A model card's markdown, with its lines (read_page would join them into one line, tables and all)."""
    key = "card:" + mid
    if key not in memo:
        try:
            _, _, raw = http(f"https://huggingface.co/{mid}/raw/main/README.md", timeout=20, max_bytes=400_000)
            memo[key] = raw.decode("utf-8", "replace")
        except Exception:
            memo[key] = ""
    return memo[key]


def lineage(mid, memo):
    """[(id, how)]: the model itself, then the model it was made from, up to two steps back (a fine-tune's or a
    quantization's card rarely has numbers; its original's does). The Tiiny's "-Turbo" ids are tried without it too."""
    out, seen = [], set()
    if not HF_ID.fullmatch(mid):
        return out
    first = [mid] + ([re.sub(r"(?i)-turbo$", "", mid)] if re.search(r"(?i)-turbo$", mid) else [])
    cur = next((m for m in first if hf_model(m, memo)), None)
    how = "itself" if cur == mid else "without -Turbo"
    for _ in range(3):
        if not cur or cur in seen:
            break
        seen.add(cur)
        out.append((cur, how))
        base = (hf_model(cur, memo).get("cardData") or {}).get("base_model")
        base = base[0] if isinstance(base, list) and base else base
        # The base comes from a card anyone can write: only a well-formed id is followed.
        cur, how = (base if isinstance(base, str) and HF_ID.fullmatch(base) and hf_model(base, memo) else None), "base model"
    return out


def evals(info):
    """The evaluation results the authors entered as data (model-index): "GPQA 71.2" each."""
    out = []
    for entry in (info.get("cardData") or {}).get("model-index") or []:
        if not isinstance(entry, dict):
            continue
        for r in entry.get("results") or []:
            if not isinstance(r, dict):
                continue  # a card's own data, in any shape: an odd entry is skipped, not the end of the review
            d = r.get("dataset") if isinstance(r.get("dataset"), dict) else {}
            ds = d.get("name") or d.get("type") or ""
            for m in r.get("metrics") or []:
                if not isinstance(m, dict):
                    continue
                v = m.get("value")
                if isinstance(v, (int, float)) and ds:
                    out.append(f"{ds} {round(v, 2)}" + (f" ({m.get('type')})" if m.get("type") not in (None, "", "accuracy", "acc") else ""))
    return out[:16]


def card_rows(card, want=None):
    """A card's benchmark tables: their header row, then the rows with numbers. A row counts if it names a benchmark
    ("| GPQA | 71.2 |"), or, in a table whose header names the benchmarks ("| Model | WER | SIM |"), if it names this
    model ([want]) or is one of the table's first 6 (the comparison it stands in). Bullet lines like "- GPQA: 71.2"
    count too. The front matter, prose and licence stay out."""
    card = re.sub(r"(?s)\A---.*?\n---\s*\n", "", card)
    out, header, bench_cols, kept = [], None, False, 0
    for line in card.splitlines():
        l = line.strip()
        if l.startswith("|"):
            cells = [c.strip(" *`") for c in l.strip("|").split("|")]
            if all(re.fullmatch(r":?-{2,}:?", c) or not c for c in cells):
                continue
            row = " | ".join(cells)
            if header is None:
                header, kept = row, 0
                bench_cols = bool(BENCH_NAMES.search(row))
                if bench_cols and NUMBER.search(row):
                    out.append(row)
                continue
            if not NUMBER.search(row):
                continue
            if BENCH_NAMES.search(row) or (bench_cols and ((want and want.search(row)) or kept < 6)):
                if header not in out:
                    out.append(header)  # which column is which
                out.append(row)
                kept += 1
        else:
            header = None
            if re.match(r"^[-*•]\s", l) and BENCH_NAMES.search(l) and NUMBER.search(l) and len(l) < 200:
                out.append(l.lstrip("-*• "))
    return out


def name_pattern(name):
    """The model's short name as it's written in tables and pages ("Arete-27B" also as "Arete 27B")."""
    short = re.sub(r"(?i)-turbo$", "", name.split("/")[-1])
    return re.compile(re.escape(short).replace(r"\-", "[- ]?"), re.I)


def site_findings(name, short):
    """Sentences about this model, with a benchmark and a number, from the benchmark sites only (a page is opened
    only when a search hit is on one of them). Nothing found is fine: the review then knows the web has nothing."""
    out = []
    try:
        hits, _ = search(f'"{short}" benchmark', count=10)
    except Exception:
        return out
    hits = [h for h in hits if on_site(h[1], BENCH_SITES)]
    want = name_pattern(short)
    for t, u, c in hits[:3]:
        try:
            text = read_page(u, 200_000)
        except Exception:
            text = c or ""
        for sent in re.split(r"(?<=[.!?])\s+|\s{2,}", text):
            if want.search(sent) and BENCH_NAMES.search(sent) and NUMBER.search(sent) and len(sent) < 400:
                out.append(f"{urllib.parse.urlsplit(u).netloc}: {sent.strip()}")
                if len(out) >= 4:
                    return out
    return out


def compare(queries, say=lambda m: None):
    """Comparisons for one round (2.6.3): per query ("OmniDocBench GLM-OCR Unlimited-OCR …"), sentences from
    leaderboard or paper pages and their snippets that name one of the round's candidates and hold a number.
    "site: sentence", at most 6 per query, 4000 characters. Such searches find the pages that rank several of them."""
    out = []
    for item in queries[:5]:  # 5 since 2.9.50 (4 before): the app sends one more, for Scientific work
        q = str(item.get("q", ""))[:200] if isinstance(item, dict) else ""
        names = [str(x) for x in (item.get("names") or [])][:20] if isinstance(item, dict) else []
        if not q or not names:
            continue
        say(f"looking for comparisons: {q[:60]}")
        want = [name_pattern(x) for x in names]
        try:
            hits, _ = search(q, count=10)
        except Exception:
            continue
        hits = [h for h in hits if on_site(h[1], COMPARE_SITES)]
        n = 0
        for t, u, c in hits[:3]:
            host = urllib.parse.urlsplit(u).netloc.removeprefix("www.")
            try:
                text = (c or "") + "  " + read_page(u, 200_000)
            except Exception:
                text = c or ""
            for sent in re.split(r"(?<=[.!?])\s+|\s{2,}", text):
                sent = sent.strip()
                line = f"{host}: {sent}"
                if (20 <= len(sent) <= 300 and NUMBER.search(sent) and any(w.search(sent) for w in want)
                        and (BENCH_NAMES.search(sent) or re.search(r"(?i)rank|score|elo|leaderboard", sent)) and line not in out):
                    out.append(line)
                    n += 1
                if n >= 6:
                    break
            if n >= 6:
                break
    return "\n".join(out)[:4000]


def research(models, say=lambda m: None):
    """Benchmark numbers for [models] ({"id", "name"}), from where they're reliable (2.6.1):
    1. the results the authors entered as data, then the benchmark rows of the model card, for the model itself and,
       for a fine-tune or quantization, the model it was made from (labelled so);
    2. only if those have no numbers: sentences naming the model with a benchmark and a number, from benchmark sites;
    3. else "no benchmark numbers found", said plainly.
    Each model gets RESEARCH_PER_MODEL."""
    out, memo = [], {}
    models = models[:14]  # 2.9.50: every model asked for, also "abliterated", "heretic" or "uncensored" ones (left out before)
    share = RESEARCH_PER_MODEL
    for n, m in enumerate(models):
        mid = str(m.get("id", ""))
        name = str(m.get("name", "") or mid).split("/")[-1]
        if not mid:
            continue
        say(f"looking up {name} ({n + 1} of {len(models)})")
        part = []
        for src, how in lineage(mid, memo):
            got = evals(hf_model(src, memo))
            rows = card_rows(hf_card(src, memo), name_pattern(src))
            label = "its model card" if how != "base model" else f"model card of {src} (the model it was made from)"
            if got:
                part.append(f"{label}, results as data: " + ", ".join(got))
            if rows:
                part.append(f"{label}, benchmark table: " + " / ".join(rows))
            if got or rows:
                break
        if not part:
            short = re.sub(r"(?i)-turbo$", "", name)
            part = site_findings(name, short) or ["no benchmark numbers found (model card, the model it was made from and benchmark sites checked)"]
        out.append((f"{mid}:\n  " + "\n  ".join(part))[:share])
    return "\n".join(out)


# The review's lookups (2.6.4): the model asks for what decides a pick, and asks again when a result raises a question.
LOOKUP_TOOLS = [
    {"type": "function", "function": {"name": "web_search", "description":
        "Search the web. Best with a benchmark or leaderboard and model names, e.g. 'OmniDocBench GLM-OCR Unlimited-OCR' "
        "or 'Qwen3.8-27B GPQA Diamond'. Returns titles, addresses and snippets.",
        "parameters": {"type": "object", "properties": {"query": {"type": "string"}}, "required": ["query"]}}},
    {"type": "function", "function": {"name": "read_page", "description":
        "Read a page found by web_search: returns its sentences and table rows with numbers that name a model or a "
        "benchmark (the rest is left out).",
        "parameters": {"type": "object", "properties": {"url": {"type": "string"}}, "required": ["url"]}}},
    {"type": "function", "function": {"name": "model_card", "description":
        "A Hugging Face model's benchmark numbers: from its card, or from the card of the model it was made from. "
        "Give the exact id, e.g. 'Qwen/Qwen3.8-27B'.",
        "parameters": {"type": "object", "properties": {"id": {"type": "string"}}, "required": ["id"]}}},
]
# Not worth a lookup: videos and social posts.
NO_LOOKUP = ("youtube.com", "youtu.be", "reddit.com", "x.com", "twitter.com", "facebook.com", "tiktok.com", "instagram.com")


def lookup(name, args, names=(), allowed=None):
    """One lookup for the review; returns what the model reads (at most 4000 characters). [allowed]: the addresses
    this round's searches found; read_page opens only those and the benchmark sites (2.9.4), so text in a result
    can't send the agent to an address of its choosing."""
    if name == "web_search":
        q = str(args.get("query", "")).strip()[:200]
        if not q:
            return "No query given."
        hits, _ = search(q, count=10)
        hits = [h for h in hits if not on_site(h[1], NO_LOOKUP)][:8]
        if allowed is not None:
            allowed.update(u for _, u, _ in hits)
        return "\n".join(f"{n + 1}. {t} — {u}\n   {(c or '')[:300]}" for n, (t, u, c) in enumerate(hits)) or "Nothing found."
    if name == "read_page":
        url = str(args.get("url", "")).strip()
        if not url.startswith(("http://", "https://")):
            return "Give a full address from web_search."
        if allowed is not None and url not in allowed:
            # Not from this round's results: only a benchmark site's own page, over https and without anything after
            # a "?" (2.9.12), so an address made up from a result's text can't carry words of the round along.
            u = urllib.parse.urlsplit(url)
            if not on_site(url, COMPARE_SITES) or u.scheme != "https" or u.query:
                return "Only addresses from this round's web_search results (or a benchmark site's page, https, without a ?…) can be read."
        text = read_page(url, 300_000)
        want = [name_pattern(x) for x in names]
        keep = []
        for sent in re.split(r"(?<=[.!?])\s+|\s{2,}", text):
            sent = sent.strip()
            if 15 <= len(sent) <= 400 and NUMBER.search(sent) and (BENCH_NAMES.search(sent) or any(w.search(sent) for w in want)):
                keep.append(sent)
        out = "\n".join(dict.fromkeys(keep))
        return (out or "No sentences with numbers on models or benchmarks. The page begins: " + text[:1200])[:4000]
    if name == "model_card":
        mid = str(args.get("id", "")).strip()
        if not HF_ID.fullmatch(mid):
            return "Give the exact id, e.g. Qwen/Qwen3.8-27B."
        return research([{"id": mid}])[:4000]
    return f"No tool {name}."


def review_round(jid, s, prompt, names, n, said):
    """One round of the review: the model thinks, looks things up as it decides (up to s["lookups"]), then answers
    with its JSON. An answer without a JSON object is asked for again without thinking. Returns the text or ""."""
    most = max(0, min(int(s.get("lookups") or 0), 20))
    msgs = [{"role": "system", "content": s.get("system") or system()}, {"role": "user", "content": prompt}]
    used, think, told = 0, True, False
    # 2.9.56 (the app's issue #12, found by Tiiny support on 29 Dec 2026): the tools stay in every request of a round.
    # Taken out once the lookups were used up, a model that still wanted one wrote the call as plain text (which passed
    # for the answer below, having braces), and the Tiiny read the conversation again, the prompt beginning differently.
    offered = most > 0
    found = set()  # addresses this round's searches returned: the only pages read_page opens (with the benchmark sites)
    for step in range(most + 3):
        said(("thinking it over" if think else "writing the list") + (f" ({used} lookups)" if used else ""))
        room = int(s.get("think_tokens") or s.get("max_tokens", 8000)) if think else int(s.get("max_tokens", 8000))
        body = {"model": s["model"], "max_tokens": min(room, 32000), "messages": msgs, "priority": LOW_PRIORITY}
        if offered:
            body["tools"] = LOOKUP_TOOLS
        if not think:
            thinking_off(body, s["model"])
        qwen_sampling(body, s["model"], think)
        check_stop(jid)
        info = {}
        try:
            got, secs = chat_streamed_retry(jid, s["model"], body, said, info=info)
        except (Stopped, NightOver):
            raise
        except Exception as e:
            check_stop(jid)
            if not think:
                log(f"Chat job, round {n + 1}: {e}; its picks stay")
                return ""
            log(f"Chat job, round {n + 1}: {e}; asked again without thinking")
            think = False
            continue
        calls = [c for _, c in sorted((info.get("calls") or {}).items()) if c.get("name")]
        if not calls and offered:
            # A lookup that came as text is read as the call it is (2.9.18, see text_tool_calls).
            read = text_tool_calls(clean(got), {t["function"]["name"] for t in LOOKUP_TOOLS})
            if read:
                calls = [{"id": "", "name": c["name"], "args": c["args"]} for c in read[0]]
                got = "\n\n".join(x for x in (read[1], read[2]) if x)
                log(f"Chat job, round {n + 1}: a lookup came as text ({', '.join(c['name'] for c in calls)}); read as the call it is")
        if calls and offered:
            for k, c in enumerate(calls):
                c["id"] = c["id"] or f"call_{used + k}"
            msgs.append({"role": "assistant", "content": got or "", "tool_calls": [
                {"id": c["id"], "type": "function", "function": {"name": c["name"], "arguments": c["args"] or "{}"}}
                for c in calls]})
            for c in calls:
                bad = False
                try:
                    args = json.loads(c["args"] or "{}")
                    if not isinstance(args, dict):
                        raise ValueError("not an object")
                except ValueError:
                    args, bad = {}, True
                check_stop(jid)
                # Past the limit, or once asked to answer without thinking: the call isn't carried out, and the model is told.
                can = used < most and think
                try:
                    res = BAD_ARGUMENTS if bad else lookup(c["name"], args, names, found) if can else "No more lookups in this round: answer now with the JSON only."
                except Exception as e:
                    res = f"That didn't work: {e}"
                if can:
                    used += 1
                    what = args.get("query") or args.get("url") or args.get("id") or ""
                    # Its length, never its words (2.10.1: they stood here, though no other search is logged with them).
                    log(f"Chat job, round {n + 1}: lookup {used}: {c['name']}, {many(len(str(what)), 'character')}")
                else:
                    log(f"Chat job, round {n + 1}: {c['name']} asked for past the limit of {most} lookups: not carried out")
                msgs.append({"role": "tool", "tool_call_id": c["id"], "content": res})
            if used >= most and not told:
                told = True
                msgs.append({"role": "user", "content": "That was the last lookup. Now answer with the JSON only."})
            continue
        got = clean(got)
        log(f"Chat job, round {n + 1}: {len(got)} characters in {int(secs) // 60} min {int(secs) % 60} s"
            + (f" after {used} lookups" if used else "") + ("" if think else " (without thinking)"))
        if "{" in got and "}" in got:
            return got
        if not think:
            return ""
        think = False
        msgs.append({"role": "user", "content": "Now answer with the JSON only."})
    return ""


def chat_rounds(jid, s, say):
    """Several questions to one model, one after the other (the recommendation review's rounds): each thought over
    first; an answer without a JSON object (it thought until its cap) asked again without thinking. The app reads
    the answers; a round that fails gives "" (its picks stay)."""
    texts, found_all = [], []
    rounds = s["rounds"][:8]
    for n, r in enumerate(rounds):
        label = str(r.get("label", ""))[:120]
        head = f"round {n + 1} of {len(rounds)}" + (f" ({label})" if label else "")

        def said(msg, head=head):
            # The streamed progress ("writing (3k characters)") keeps the round in front: each round counts from 0.
            say(f"{head}: {msg}")
        # The web's findings on this round's candidates (from 2.5.14): before the question, so the model weighs them.
        prompt = str(r.get("prompt", ""))
        found = ""
        if isinstance(r.get("research"), list) and r["research"]:
            check_stop(jid)
            found = research(r["research"], said)
            none = found.count("no benchmark numbers found")
            log(f"Chat job, round {n + 1}: looked up {len(r['research'])} models on the web, numbers for "
                f"{len(r['research']) - none} ({len(found)} characters)")
            if found:
                prompt += "\n\n" + str(r.get("research_head") or "Found on the web:") + "\n" + found
        if isinstance(r.get("compare"), list) and r["compare"]:
            check_stop(jid)
            compared = compare(r["compare"], said)
            log(f"Chat job, round {n + 1}: {len(r['compare'])} comparison searches, {compared.count(chr(10)) + 1 if compared else 0} lines found")
            if compared:
                prompt += "\n\n" + str(r.get("compare_head") or "Comparisons found:") + "\n" + compared
        found_all.append(found)
        # Older apps send no "lookups": the same round without tools.
        names = [str(m.get("name") or m.get("id", "")).split("/")[-1] for m in (r.get("research") or []) if isinstance(m, dict)]
        text = review_round(jid, s, prompt, names, n, said)
        texts.append(text)
    if not any(texts):
        raise RuntimeError("No round gave an answer in the expected form.")
    # The findings go back too: the app shows them with each pick (what the web said).
    return {"texts": texts, "research": found_all}, f"{sum(1 for t in texts if t)} of {len(texts)} rounds answered"
