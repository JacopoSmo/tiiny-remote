"""Tiiny Remote NAS agent, part: The decision test, asked as the app asks it.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

# --- the decision test, asked as the app asks it (DecisionTest.kt) ---

def decide_depth(model, kind, q, s):
    """One model's depth for [q] (low / medium / high, None if unclear) and, for a classification model, whether it
    would send the question to the helper (Low at the "easy" share or more)."""
    if kind == "classify":
        body = {"model": model, "state": s.get("state_prefix", "") + q[:2000],
                "questions": {"depth": {"type": "choice", "instructions": s.get("instructions", ""), "criteria": s.get("criteria", {})}}}
        # 60 s (2.9.24; 30 before): Tiiny's pages give 20 to 60 s for an answer while an image or a video is made.
        code, o = call_json("POST", "/v1/systemone", body, 60)
        if code >= 300:
            raise RuntimeError(error_text(o))
        a = ((o.get("answers") or {}).get("depth")) or {}
        probs = {k: float(v) for k, v in (a.get("probabilities") or {}).items()
                 if k in DEPTHS and isinstance(v, (int, float)) and not isinstance(v, bool) and math.isfinite(v)}
        pick = str(a.get("choice") or a.get("answer") or "").lower() or None
        pick = pick if pick in DEPTHS else None
        raw = pick
        # Unsure (its first choice under 60%): the deeper of its first two, as the app does (ties in Low, Medium, High order).
        ranked = sorted(probs.items(), key=lambda kv: (-kv[1], DEPTHS.index(kv[0])))
        if pick and len(ranked) >= 2 and ranked[0][1] < 0.6:
            pick = max((ranked[0][0], ranked[1][0]), key=DEPTHS.index)
        easy = probs.get("low", 1.0 if raw == "low" else 0.0)
        return pick, easy >= float(s.get("easy", 0.75))
    # 16 tokens, as the app (5 cut some models off before the word). The question as quoted material in the user
    # message where the app sends the template (2.9.9, app 5.8.28: bigger models answered the bare question).
    template, slot = s.get("depth_user"), s.get("depth_slot") or "{message}"
    if isinstance(template, str) and slot in template:
        user = template.replace(slot, re.sub(r"(?i)<(\s*/?\s*)message", r"<\1 message", q[:2000]))
    else:
        user = q[:2000]
    a = chat_once(model, s.get("depth_system", ""), user, 16, timeout=30)
    got = depth_word(a)
    if got is None:
        raise NoRating(f"answered {a[:80]!r}: no rating in it")
    return got, False


def passage_yes(model, state, s):
    """How likely "yes" is for one question-and-passage text (None: no answer)."""
    body = {"model": model, "state": state,
            "questions": {"helps": {"type": "noul", "instructions": s.get("passage_instructions", "")}}}
    code, o = call_json("POST", "/v1/systemone", body, 60)
    if code >= 300:
        raise RuntimeError(error_text(o))
    v = ((o.get("answers") or {}).get("helps") or {}).get("noul")
    return float(v) if isinstance(v, (int, float)) and not isinstance(v, bool) and math.isfinite(v) else None


def pct(v):
    """A likelihood as the app writes it: whole percent, halves up."""
    return f"{int(v * 100 + 0.5)}%"


def passages_asked(jid, m, pairs, s, say_m):
    """The project-search set for one loaded classification model: right answers, helpful passages called no, and
    the missed pairs in words (2.9.47, the app's PassageCheck.missLine)."""
    goes_at = float(s.get("passage_goes_at", 0.25))
    right = lost = 0
    misses = []
    failed = False
    k = 0
    while k < len(pairs):
        state, helps = pairs[k][0], bool(pairs[k][1])
        check_stop(jid)
        phone_first(jid, say_m)
        say_m(f"{m.get('name')}: project search, pair {k + 1} of {len(pairs)}")
        try:
            yes = passage_yes(m["id"], state, s)
        except (Stopped, NightOver):
            raise
        except Exception as e:  # noqa: BLE001  (no answer counts as wrong, as in the app)
            check_stop(jid, False)
            if taken_away(jid, [m["id"]], say_m):
                continue  # the same pair once more
            if not failed:  # 2.9.51: the first one is said; it counted as wrong without a word
                failed = True
                log(f"Decision test, {m.get('name')}: project search, pair {k + 1}: no answer ({str(e)[:120]}); it counts as wrong")
            yes = None
        k += 1
        goes = yes is not None and yes <= goes_at
        if yes is not None and goes != helps:
            right += 1
        else:
            label = pairs[k - 1][2] if len(pairs[k - 1]) > 2 else f"pair {k}"
            misses.append(f"{label} → {'helps' if helps else "doesn't help"} expected; "
                          + (f"yes {pct(yes)}" if yes is not None else "no answer"))
        if helps and goes:
            lost += 1
    return right, lost, misses


def probe_asked(jid, m, probe, say_m):
    """Each request of the app's trial asked of the decision model as it stands (its id, the text, the questions);
    back goes what the Tiiny answered for each, by id (None: no answer). Only this one path is ever asked."""
    got = {}
    k = 0
    while k < len(probe):
        pid, state, questions = probe[k]
        check_stop(jid)
        phone_first(jid, say_m)
        say_m(f"{m.get('name')}: wording trial, request {k + 1} of {len(probe)}")
        answers = None
        try:
            code, o = call_json("POST", "/v1/systemone", {"model": m["id"], "state": state, "questions": questions}, 60)
            if code < 300 and isinstance(o.get("answers"), dict):
                answers = o["answers"]
        except (Stopped, NightOver):
            raise
        except Exception:  # noqa: BLE001  (no answer is an answer here)
            check_stop(jid, False)
            if taken_away(jid, [m["id"]], say_m):
                continue  # the same request once more
        k += 1
        got[pid] = answers
    return got


ROUTES = ("web", "files", "nothing")


def route_probs(model, state, s):
    """The likelihood of each route for one message (None: no answer); an answer with only a choice counts as sure."""
    body = {"model": model, "state": state,
            "questions": {"needs": {"type": "choice", "instructions": s.get("route_instructions", ""),
                                    "criteria": s.get("route_criteria", {})}}}
    code, o = call_json("POST", "/v1/systemone", body, 60)
    if code >= 300:
        raise RuntimeError(error_text(o))
    a = ((o.get("answers") or {}).get("needs")) or {}
    probs = {k: float(v) for k, v in (a.get("probabilities") or {}).items()
             if k in ROUTES and isinstance(v, (int, float)) and not isinstance(v, bool) and math.isfinite(v)}
    if probs:
        return probs
    pick = str(a.get("choice") or a.get("answer") or "").lower()
    return {k: 1.0 if k == pick else 0.0 for k in ROUTES} if pick in ROUTES else None


def routes_asked(jid, m, routes, s, say_m):
    """The web-and-files set for one loaded classification model: first choices right, and needed searches the app
    would leave out (the wanted route at the "leave at" share or less)."""
    leave_at = float(s.get("route_leave_at", 0.25))
    right = lost = 0
    misses = []
    failed = False
    k = 0
    while k < len(routes):
        state, want = routes[k][0], routes[k][1]
        check_stop(jid)
        phone_first(jid, say_m)
        say_m(f"{m.get('name')}: web and files, message {k + 1} of {len(routes)}")
        try:
            probs = route_probs(m["id"], state, s)
        except (Stopped, NightOver):
            raise
        except Exception as e:  # noqa: BLE001  (no answer counts as wrong, as in the app)
            check_stop(jid, False)
            if taken_away(jid, [m["id"]], say_m):
                continue  # the same message once more
            if not failed:  # 2.9.51: the first one is said; it counted as wrong without a word
                failed = True
                log(f"Decision test, {m.get('name')}: web and files, message {k + 1}: no answer ({str(e)[:120]}); it counts as wrong")
            probs = None
        k += 1
        ok = out = False
        if probs:
            first = max(ROUTES, key=lambda x: (probs.get(x, -1.0), -ROUTES.index(x)))
            ok = first == want
            out = want != "nothing" and want in probs and probs[want] <= leave_at
            right += ok
            lost += out
        if not ok or out:
            # The missed message in words (2.9.47, the app's RouteCheck.missLine).
            label = routes[k - 1][2] if len(routes[k - 1]) > 2 else f"message {k}"
            said = ", ".join(f"{x} {pct(probs[x])}" for x in ROUTES if x in probs) if probs else "no answer"
            misses.append(f"{label} → {want} expected; {said}" + ("; the search would be left out" if out else ""))
    return right, lost, misses


class NoRating(RuntimeError):
    """A chat model's reply held no rating: it began to answer the question itself."""


def depth_word(reply):
    """The rating in a reply, as the app reads it (DecisionTest.depthWord): exactly one of the three words, in a reply
    that is short or begins with it."""
    words = re.sub(r"[^A-Z]+", " ", str(reply).upper()).split()
    found = list(dict.fromkeys(w for w in words if w in ("LOW", "MEDIUM", "HIGH")))
    if len(found) != 1:
        return None
    return found[0].lower() if len(words) <= 6 or words[0] == found[0] else None


DEPTHS = ["low", "medium", "high"]


def run_decision(j, say):
    """The decision test (2.7.9): each model loaded alone in turn, the same questions with a known depth."""
    s = j["spec"]
    qs = [(str(x[0]), str(x[1])) for x in (s.get("questions") or []) if isinstance(x, list) and len(x) == 2]
    models = [m for m in (s.get("models") or []) if isinstance(m, dict) and isinstance(m.get("id"), str) and m["id"]]
    # Models through in an earlier start of this job aren't asked twice (2.9.12).
    out = [r for r in partial_of(j["id"]).get("results") or [] if isinstance(r, dict) and r.get("id") and not r.get("error")]
    if not qs:
        return {"results": out}, "no questions"
    for i, m in enumerate(models):
        check_stop(j["id"])
        kind = m.get("kind", "chat")
        if any(r["id"] == m["id"] for r in out):
            continue
        began = time.time()

        def say_m(msg, i=i):
            say(f"model {i + 1} of {len(models)}, {msg}" if len(models) > 1 else msg)
        try:
            only_loaded(j["id"], [m["id"]], say_m)
        except (Stopped, NightOver):
            raise
        except Exception as e:
            check_stop(j["id"], False)  # "Stop now" cuts the request: a stop, not a failure (2.9.12)
            log(f"Decision test, {m.get('name')}: couldn't load ({e})")
            # Shown as not answered, so the app lists it rather than leaving it out; "error" says it never ran
            # (2.9.12: an app from 5.8.31 on doesn't rank it as 0 right).
            gone = {"id": m["id"], "name": m.get("name", m["id"]), "kind": kind, "right": 0, "asked": len(qs),
                    "failed": len(qs), "easy": -1, "wrong": -1, "error": f"couldn't load ({e})"[:300]}
            if isinstance(m.get("npu"), (int, float)) and not isinstance(m.get("npu"), bool):
                gone["npu"] = m["npu"]
            out.append(gone)
            continue
        right = failed = answered = 0
        logged = False
        secs, sent, misses = [], [], []
        k = 0
        while k < len(qs):
            q, want = qs[k]
            check_stop(j["id"])
            phone_first(j["id"], say_m)
            say_m(f"{m.get('name')}: question {k + 1} of {len(qs)}")
            t0 = time.monotonic()
            try:
                got, easy = decide_depth(m["id"], kind, q, s)
            except (Stopped, NightOver):
                raise
            except Exception as e:
                check_stop(j["id"], False)  # "Stop now" cuts the request: a stop, not a failure (2.9.12)
                if not isinstance(e, NoRating) and taken_away(j["id"], [m["id"]], say_m):
                    continue  # the same question once more (2.9.42)
                answered += isinstance(e, NoRating)
                # Said once a model (12 lines of the same say nothing more).
                if not logged:
                    logged = True
                    log(f"Decision test, {m.get('name')}: {e}")
                got, easy = None, False
            k += 1
            secs.append(time.monotonic() - t0)
            sent.append(easy)
            if got is None:
                failed += 1
            elif got == want:
                right += 1
            if got != want:
                misses.append([q[:300], want, got or ""])  # 2.9.41: the question, its depth, the one given
        low = [k for k, (_q, w) in enumerate(qs) if w == "low"]
        r = {"id": m["id"], "name": m.get("name", m["id"]), "kind": kind, "right": right, "asked": len(qs),
             "median": sorted(secs)[len(secs) // 2], "failed": failed, "answered": answered,
             # How it was asked: the app keeps results asked another way apart (they don't compare).
             "v": int(s.get("method", 1)) if isinstance(s.get("depth_user"), str) else 1,
             "easy": sum(1 for k in low if sent[k]) if kind == "classify" else -1,
             "wrong": sum(1 for k, (_q, w) in enumerate(qs) if w != "low" and sent[k]) if kind == "classify" else -1}
        r["misses"] = misses
        # The project-search set (2.9.46, app 5.8.116): a classification model says for each pair whether the passage
        # helps answer the question. Judged as the app acts: a passage "goes" only at a clear no.
        # From 2.9.47 an entry may carry a third part, its short name, for the list of missed ones.
        pairs = [x for x in (s.get("passages") or []) if isinstance(x, list) and len(x) in (2, 3) and isinstance(x[0], str)]
        if kind == "classify" and pairs:
            p_right, p_lost, p_misses = passages_asked(j["id"], m, pairs, s, say_m)
            r["p_right"], r["p_asked"], r["p_lost"], r["p_misses"] = p_right, len(pairs), p_lost, p_misses
        # The web-and-files set (2.9.46, app 5.8.116): what a message needs: the web, the project's files, or neither.
        routes = [x for x in (s.get("routes") or []) if isinstance(x, list) and len(x) in (2, 3) and all(isinstance(v, str) for v in x)]
        if kind == "classify" and routes:
            r_right, r_lost, r_misses = routes_asked(j["id"], m, routes, s, say_m)
            r["r_right"], r["r_asked"], r["r_lost"], r["r_misses"] = r_right, len(routes), r_lost, r_misses
        # The app's wording trial (2.9.48, app 5.8.118): requests asked as they are; the app judges the answers.
        probe = [x for x in (s.get("probe") or []) if isinstance(x, list) and len(x) == 3 and isinstance(x[0], str)
                 and isinstance(x[1], str) and isinstance(x[2], dict)][:200]
        if kind == "classify" and probe:
            r["probe"] = probe_asked(j["id"], m, probe, say_m)
        if isinstance(m.get("npu"), (int, float)):
            r["npu"] = m["npu"]
        r["took"] = round(time.time() - began, 1)  # loading included (2.9.31): what the app's estimates rest on
        out.append(r)
        partial_keep(j["id"], {"results": list(out)})
    return {"results": out}, f"{sum(1 for r in out if not r.get('error'))} of {len(models)} models tested"


# --- the temperature test, asked as the app asks it (TempTest.kt, app 5.8.28) ---

def temp_ask(jid, model, messages, temp, think, stop_at_think=False, more=None, right=""):
    """One streamed request, timed by the clock, as the app's TempTest.ask: returns its measurements and (for the
    requests after it) the thinking's text. [stop_at_think]: asked to end where the thinking ends; cut here if it
    writes on ("wrote on")."""
    body = {"model": model, "messages": messages, "stream": True, "max_tokens": 6000}
    mode = thinking_mode(model)
    if mode == "always":
        body["reasoning_effort"] = "medium" if think else "low"
    else:
        body["chat_template_kwargs"] = {"enable_thinking": bool(think and mode == "switch")}
    if "qwen" in model.lower():
        body.update({"top_p": 0.95 if think else 0.8, "top_k": 20})
    body["temperature"] = temp
    if stop_at_think:
        body["stop"] = ["</think>"]
    body.update(more or {})
    out = {"secs": 0.0, "right": False, "prompt": 0, "cached": 0, "thought": False, "reasoned": False}
    content, reasoning, wrote = [], [], False
    t0 = time.monotonic()
    try:
        code, r = call("POST", "/v1/chat/completions", body, STREAM_IDLE_S, stream=True)
    except Lost as e:
        check_stop(jid, step_ok=False)
        return dict(out, secs=time.monotonic() - t0, why=str(e)), ""
    try:
        if code >= 300:
            return dict(out, secs=time.monotonic() - t0, why=f"HTTP {code}: {r.read(300).decode('utf-8', 'replace')}"), ""
        for raw in r:
            check_stop(jid, step_ok=False)
            line = raw.decode("utf-8", "replace").strip()
            if not line.startswith("data:"):
                continue
            data = line[5:].strip()
            if data == "[DONE]":
                break
            try:
                o = json.loads(data)
                d = ((o.get("choices") or [{}])[0]).get("delta") or {}
            except (ValueError, AttributeError, IndexError):
                continue
            failed = stream_error(o)  # an error frame in the stream (2.9.24): the answer was cut
            if failed:
                out["why"] = f"The Tiiny ended the answer before its end: {failed}"
                break
            count_tokens(o)
            u = o.get("usage")
            if isinstance(u, dict):
                out["prompt"] = int(u.get("prompt_tokens") or out["prompt"])
                out["cached"] = int(((u.get("prompt_tokens_details") or {}).get("cached_tokens")) or out["cached"])
            if isinstance(d.get("content"), str):
                content.append(d["content"])
                wrote = wrote or bool(d["content"].strip())
            piece = d.get("reasoning_content") or d.get("reasoning")
            if isinstance(piece, str):
                reasoning.append(piece)
            if stop_at_think and wrote:
                out["why"] = "wrote on"
                break
    except (OSError, httpclient.HTTPException) as e:
        check_stop(jid, step_ok=False)
        out["why"] = f"Lost the connection to the Tiiny ({e})."
    finally:
        r.close()
        r.tr_conn.close()
        with LOCK:
            JOB_CONNS.discard(r.tr_conn)
    thinking = "".join(reasoning)
    out.update(secs=time.monotonic() - t0, right=bool(right and re.search(right, "".join(content))),
               thought=len(thinking) > 200, reasoned=bool(thinking.strip()))
    return out, thinking


def temp_model(jid, m, s, say):
    """The conversations for one loaded model: the four requests each, as far as they go (as TempTest.measure).
    [tasks] (2.9.40, sent by app 5.8.101): each with its own question and right answer, the longer task among them;
    without them the two conversations of before."""
    question, right = str(s.get("question", "")), str(s.get("right", ""))
    names = [str(x) for x in (s.get("phases") or ["Short question", "Long conversation"])][:2]
    asks = [(n, long, question, right) for n, long in zip(names, [False, True])]
    sent = [t for t in (s.get("tasks") or []) if isinstance(t, dict) and isinstance(t.get("question"), str) and t["question"]]
    if sent:
        asks = [(str(t.get("name", "")), bool(t.get("long")), t["question"], str(t.get("right", ""))) for t in sent][:6]
    think, answer = float(m.get("think", 0.93)), float(m.get("answer", 0.7))
    phases = []
    for name, long, question, right in asks:
        q = (str(s.get("filler", "")) + "\n\n" if long else "") + question
        say(f"{name}: one request")
        one, _ = temp_ask(jid, m["id"], [{"role": "user", "content": q}], think, True, right=right)
        ph = {"name": name, "one": one}
        phases.append(ph)
        if one.get("why"):
            continue
        say(f"{name}: thinking alone")
        a, thinking = temp_ask(jid, m["id"], [{"role": "user", "content": q}], think, True, stop_at_think=True, right=right)
        ph["a"] = a
        if (a.get("why") and a["why"] != "wrote on") or not a["reasoned"]:
            continue
        say(f"{name}: the answer, continued")
        ph["b"], _ = temp_ask(jid, m["id"], [{"role": "user", "content": q},
                                           {"role": "assistant", "content": f"<think>\n{thinking.strip()}\n</think>\n\n"}],
                              answer, True, more={"continue_final_message": True, "add_generation_prompt": False}, right=right)
        say(f"{name}: the answer, handed over")
        handed = q + str(s.get("handover_head", "\n\nYour reasoning so far:\n")) + thinking.strip() + str(s.get("handover_tail", "\n\nGive the final answer now."))
        ph["h"], _ = temp_ask(jid, m["id"], [{"role": "user", "content": handed}], answer, False, right=right)
    return phases


def run_temperature(j, say):
    """The temperature test (2.9.9): each model loaded alone in turn; the measurements go back, the app writes the report."""
    s = j["spec"]
    models = [m for m in (s.get("models") or []) if isinstance(m, dict) and isinstance(m.get("id"), str) and m["id"]]
    # Models through in an earlier start of this job aren't tested twice (2.9.12).
    out = [r for r in partial_of(j["id"]).get("results") or [] if isinstance(r, dict) and r.get("id") and not r.get("error")]
    done = {r["id"] for r in out}
    for i, m in enumerate(models):
        check_stop(j["id"])
        if m["id"] in done:
            continue

        def say_m(msg, i=i, m=m):
            say((f"model {i + 1} of {len(models)}, " if len(models) > 1 else "") + f"{m.get('name', m['id'])}: {msg}")
        r = {"id": m["id"], "name": m.get("name", m["id"]), "think": m.get("think", 0.93), "answer": m.get("answer", 0.7), "phases": []}
        try:
            while True:
                began = time.time()
                only_loaded(j["id"], [m["id"]], say_m)
                r["phases"] = temp_model(j["id"], m, s, say_m)
                # Its model unloaded from outside meanwhile (2.9.42): this model from its start again.
                if not (any(isinstance(x, dict) and x.get("why") for ph in r["phases"] for x in ph.values())
                        and taken_away(j["id"], [m["id"]], say_m, reload=False)):
                    break
            r["took"] = round(time.time() - began, 1)  # loading included (2.9.31): what the app's estimates rest on
        except (Stopped, NightOver):
            # The model it was on has no verdict: not kept (it is tested from its start when the job goes on).
            raise
        except Exception as e:
            check_stop(j["id"], False)  # "Stop now" cuts the request: a stop, not a failure (2.9.12)
            log(f"Temperature test, {m.get('name')}: {e}")
            r["error"] = str(e)[:300]
        out.append(r)
        partial_keep(j["id"], {"results": list(out)})
    return {"results": out}, f"{sum(1 for r in out if not r.get('error'))} of {len(models)} models tested"


def npu_mem_why():
    """((used MB, total MB), "") as the Tiiny measures its NPU's memory, or (None, why there is no figure). The reason
    names the answer's fields and the two values only: nothing that identifies the device."""
    try:
        s = tiiny("/api/v1/npu/status", timeout=10, retries=False)
        if not isinstance(s, dict):
            return None, f"the answer is a {type(s).__name__}, not an object"
        devs = s.get("devices")
        if not (isinstance(devs, list) and devs and isinstance(devs[0], dict)):
            return None, "no device in the answer; it holds: " + ", ".join(sorted(map(str, s)))[:200]
        used, total = devs[0].get("mem_used_mb"), devs[0].get("mem_total_mb")
        if isinstance(used, (int, float)) and not isinstance(used, bool) and isinstance(total, (int, float)) and not isinstance(total, bool) and total:
            return (float(used), float(total)), ""
        return None, f"mem_used_mb is {used!r}, mem_total_mb is {total!r}"[:200]
    except Exception as e:  # noqa: BLE001
        return None, f"{type(e).__name__}: {e}"[:200]


def npu_mem():
    """(used MB, total MB) of the NPU's memory as the Tiiny measures it, or None when it doesn't say."""
    return npu_mem_why()[0]


MEM_FIRST_WAIT_S = 30  # how long the reading with the model loaded is asked for before the test gives up


def npu_mem_first(jid):
    """The reading a memory test needs (the model is loaded), asked again every [MEM_SETTLE_S] for up to
    [MEM_FIRST_WAIT_S]; then the test says what the Tiiny answered (2.9.33)."""
    until, why = time.time() + MEM_FIRST_WAIT_S, ""
    while True:
        m = npu_mem()
        if m:
            return m
        m, why = npu_mem_why()  # asked once more, for the reason
        if m:
            return m
        if time.time() >= until:
            break
        check_stop(jid, step_ok=False)
        time.sleep(MEM_SETTLE_S)
    raise RuntimeError(f"The Tiiny gave no figure for its NPU memory in {MEM_FIRST_WAIT_S} s ({why}).")


MEM_STEADY_MB = 64    # two readings this close are the same figure
MEM_STEADY_FROM = 1   # from this further reading on a figure that agrees with the one before stands (3 in 2.9.35)
MEM_STEADY_MOST = 10  # after this many the last one is taken as it is


def mem_steady(jid, first):
    """The reading after a load, once it stands (2.9.35): read on every [MEM_SETTLE_S] until two in a row agree within
    [MEM_STEADY_MB]. Catches a figure that is still moving; a model that takes its memory only at work reads the same
    low figure twice (Qwen-Image-2.1: 0.0 GB loaded and idle, 22 Dec 2026). Returns the last reading taken (the first,
    if no more come)."""
    last = first
    for i in range(1, MEM_STEADY_MOST + 1):
        check_stop(jid, step_ok=False)
        time.sleep(MEM_SETTLE_S)
        m = npu_mem()
        if not m:
            break
        same = abs(m[0] - last) <= MEM_STEADY_MB
        last = m[0]
        if same and i >= MEM_STEADY_FROM:
            break
    return last


MEM_EVERY_S = 2   # how often the memory is read while a request of the memory test runs
MEM_SETTLE_S = 3  # after a load or an unload, before the memory is read


class MemPeak:
    """The highest reading of the NPU's memory while a request runs, read every [MEM_EVERY_S] s on a thread of its own
    (the request holds this one). 22 Dec 2026: an image model's memory came only while it made an image."""

    def __init__(self):
        self.peak, self._stop, self._t = None, threading.Event(), None

    def __enter__(self):
        app = getattr(CTX, "app", "normal")

        def loop():
            CTX.app = app  # the thread asks the same app's Tiiny
            while not self._stop.wait(MEM_EVERY_S):
                m = npu_mem()
                if m and (self.peak is None or m[0] > self.peak):
                    self.peak = m[0]
        self._t = threading.Thread(target=loop, daemon=True)
        self._t.start()
        return self

    def __exit__(self, *_exc):
        self._stop.set()
        if self._t is not None:
            self._t.join(timeout=15)
        return False


def mem_model(jid, m, say):
    """One model's memory, measured with nothing else loaded: the NPU empty, the model loaded, at work twice (the
    highest reading of each request), and after. The request is the app's (its smallest for the model's kind); a
    model whose kind has none is measured loaded only. A request the Tiiny refuses leaves the loading figures and
    says so: nothing is made up."""
    r = {}
    only_loaded(jid, [], say)
    time.sleep(MEM_SETTLE_S)
    # The empty NPU (2.9.34): read if the Tiiny says it, asked once. 22 Dec 2026: with no model loaded its status lists
    # no NPU at all ("devices" empty) for 30 s and more, so the start then counts as nothing and the result says so
    # ("no_base"): the figure is everything on the NPU with only this model loaded.
    empty = npu_mem()
    began = time.time()
    only_loaded(jid, [m["id"]], say)
    r["load_s"] = round(time.time() - began, 1)
    time.sleep(MEM_SETTLE_S)
    say("reading the NPU's memory")
    first, r["total"] = npu_mem_first(jid)
    r["loaded"] = mem_steady(jid, first)
    r["base"] = empty[0] if empty else 0.0
    if not empty:
        r["no_base"] = True
    req = m.get("request")
    if isinstance(req, dict) and isinstance(req.get("path"), str) and req["path"].startswith("/v1/"):
        for k, word in (("work", "first"), ("work2", "second")):
            check_stop(jid)
            say(f"its {word} request")
            code, raw = 0, b""
            for attempt in range(4):
                with MemPeak() as p:
                    asked = time.time()
                    code, raw = call("POST", req["path"], req.get("body"), int(req.get("timeout", 900)))
                    secs = time.time() - asked
                # "backend fail" for a moment just after a load: asked again, as everywhere.
                if code < 300 or b"backend fail" not in raw[:2000] or attempt == 3:
                    break
                time.sleep(10)
            if code >= 300:
                r["refused"] = f"HTTP {code}: " + raw[:200].decode("utf-8", "replace")
                break
            now = npu_mem()
            seen = [x for x in (p.peak, now[0] if now else None) if x is not None]
            r[k] = max(seen) if seen else None
            r[k + "_s"] = round(secs, 1)
        time.sleep(MEM_SETTLE_S)
        r["after"] = (npu_mem() or (None,))[0]
    return r


def run_memory(j, say):
    """The memory test (2.9.31): each model alone on the NPU in turn; the readings go back, the app reckons."""
    s = j["spec"]
    models = [m for m in (s.get("models") or []) if isinstance(m, dict) and isinstance(m.get("id"), str) and m["id"]]
    out = [r for r in partial_of(j["id"]).get("results") or [] if isinstance(r, dict) and r.get("id") and not r.get("error")]
    done = {r["id"] for r in out}
    for i, m in enumerate(models):
        check_stop(j["id"])
        if m["id"] in done:
            continue

        def say_m(msg, i=i, m=m):
            say((f"model {i + 1} of {len(models)}, " if len(models) > 1 else "") + f"{m.get('name', m['id'])}: {msg}")
        try:
            while True:
                r = {"id": m["id"], "name": m.get("name", m["id"])}
                began = time.time()
                broke = None
                try:
                    r.update(mem_model(j["id"], m, say_m))
                except (Stopped, NightOver):
                    raise
                except Exception as e:  # noqa: BLE001
                    check_stop(j["id"], False)
                    broke = e
                # Its model unloaded from outside meanwhile (2.9.42): measured from the start again.
                if (broke or r.get("refused")) and taken_away(j["id"], [m["id"]], say_m, reload=False):
                    continue
                if broke:
                    raise broke
                break
        except (Stopped, NightOver):
            raise
        except Exception as e:  # noqa: BLE001
            check_stop(j["id"], False)
            log(f"Memory test, {m.get('name')}: {e}")
            r["error"] = str(e)[:300]
        r["took"] = round(time.time() - began, 1)
        out.append(r)
        partial_keep(j["id"], {"results": list(out)})
    return {"results": out}, f"{sum(1 for r in out if not r.get('error'))} of {len(models)} models measured"


def run_reuse(j, say):
    """The reuse check (2.9.32): how much of a long prompt the Tiiny doesn't read again. Each model loaded alone, asked
    twice with the same long beginning (the Temperature test's notes, about 20,000 characters) and another question:
    the second request's "cached of prompt tokens" and the seconds of both go back. A stamp of its own before the
    notes makes the first request a fresh one, whatever was asked before."""
    s = j["spec"]
    models = [m for m in (s.get("models") or []) if isinstance(m, dict) and isinstance(m.get("id"), str) and m["id"]]
    out = [r for r in partial_of(j["id"]).get("results") or [] if isinstance(r, dict) and r.get("id") and not r.get("error")]
    done = {r["id"] for r in out}
    for i, m in enumerate(models):
        check_stop(j["id"])
        if m["id"] in done:
            continue

        def say_m(msg, i=i, m=m):
            say((f"model {i + 1} of {len(models)}, " if len(models) > 1 else "") + f"{m.get('name', m['id'])}: {msg}")
        r = {"id": m["id"], "name": m.get("name", m["id"])}
        began = time.time()

        def two_requests():
            only_loaded(j["id"], [m["id"]], say_m)
            head = f"Run {j['id']}-{i}-{int(time.time())}. " + str(s.get("filler", "")) + "\n\n"
            say_m("the first request")
            a, _ = temp_ask(j["id"], m["id"], [{"role": "user", "content": head + str(s.get("q1", ""))}], 0.0, False, more={"max_tokens": 200})
            if a.get("why"):
                raise RuntimeError(a["why"])
            say_m("the second request")
            b, _ = temp_ask(j["id"], m["id"], [{"role": "user", "content": head + str(s.get("q2", ""))}], 0.0, False, more={"max_tokens": 200})
            if b.get("why"):
                raise RuntimeError(b["why"])
            r.update({"prompt": b.get("prompt", 0), "cached": b.get("cached", 0), "cold_s": round(a.get("secs", 0.0), 1), "warm_s": round(b.get("secs", 0.0), 1)})
        try:
            while True:
                try:
                    began = time.time()
                    two_requests()
                    break
                except (Stopped, NightOver):
                    raise
                except Exception:  # noqa: BLE001
                    check_stop(j["id"], False)
                    if not taken_away(j["id"], [m["id"]], say_m, reload=False):
                        raise
        except (Stopped, NightOver):
            raise
        except Exception as e:  # noqa: BLE001
            check_stop(j["id"], False)
            log(f"Reuse check, {m.get('name')}: {e}")
            r["error"] = str(e)[:300]
        r["took"] = round(time.time() - began, 1)
        out.append(r)
        partial_keep(j["id"], {"results": list(out)})
    return {"results": out}, f"{sum(1 for r in out if not r.get('error'))} of {len(models)} models checked"


def translate_grade_prompt(src, dst, items, scale):
    """The grader's prompt for one direction, word for word as the app's TranslateTest.gradePrompt. [items]: (the
    source text, what must be right, the translation)."""
    out = [f"Source language: {src}. Target language: {dst}.", ""]
    for n, (text, key, got) in enumerate(items, 1):
        out += [f"{n}. Source: {text}", f"   Must get right: {key}", f"   Translation: {got}", ""]
    out.append(scale.replace("{language}", dst))
    return "\n".join(out)


def translate_marks(reply, n):
    """The marks for items 1..n from the grader's answer ({"1": {"mark": 8, "why": "…"}, …}), as the app's
    TranslateTest.parseMarks: (mark 0-10 or None, a few words why) each. A mark outside 0-10 is no mark."""
    def mark(v):
        if isinstance(v, bool) or not isinstance(v, (int, float)):
            try:
                v = float(str(v).strip())
            except ValueError:
                return None
        return float(v) if 0 <= v <= 10 else None
    o = None
    a, b = reply.find("{"), reply.rfind("}")
    if 0 <= a < b:
        try:
            o = json.loads(reply[a:b + 1])
        except ValueError:
            o = None
    out = []
    for k in range(1, n + 1):
        v = o.get(str(k)) if isinstance(o, dict) else None
        if isinstance(v, dict):
            out.append((mark(v.get("mark")), str(v.get("why") or "")[:200]))
        elif v is not None:
            out.append((mark(v), ""))
        else:
            m = re.search(r'"?' + str(k) + r'"?\s*:\s*\{[^{}]*?"mark"\s*:\s*"?(\d+(?:\.\d+)?)', reply)
            out.append((mark(m.group(1)) if m else None, ""))
    return out


TRANSLATE_ROOM = 600  # tokens for one translation of one to three sentences, and for one direction's marks


def run_translate(j, say):
    """The Translate test (2.9.37): each model alone on the Tiiny translates the app's fixed texts (one to three
    sentences, rising levels; four or five a language) in every direction between the chosen languages, with the
    Translate page's own prompt, the app's fixed seed and temperature 0 (2.9.38: two runs gave two translations);
    then the grader marks each direction's translations against the app's key (what must be right), 0 to 10 each.
    The grader's own translations are marked by the second grader where the app named one. Texts, prompts and the
    scale all come with the job, so the phone's run and this one ask the same. Each finished direction is kept."""
    s = j["spec"]
    models = [m for m in (s.get("models") or []) if isinstance(m, dict) and isinstance(m.get("id"), str) and m["id"]]
    texts = s.get("texts") if isinstance(s.get("texts"), dict) else {}
    systems = s.get("systems") if isinstance(s.get("systems"), dict) else {}
    langs = [x for x in (s.get("langs") or []) if isinstance(x, str) and isinstance(texts.get(x), list) and texts[x] and systems.get(x)]
    pairs = [(a, b) for a in langs for b in langs if a != b]
    judge, judge2 = s.get("judge") or {}, s.get("judge2") or {}
    seed = s.get("seed") if isinstance(s.get("seed"), int) else None
    if not models or not pairs or not judge.get("id"):
        raise RuntimeError("The Translate test needs models, two languages at least and a grader.")
    part = partial_of(j["id"])
    answers = {k: dict(v) for k, v in (part.get("answers") or {}).items() if isinstance(v, dict)}  # model -> "a>b" -> texts
    took = {k: dict(v) for k, v in (part.get("took") or {}).items() if isinstance(v, dict)}        # model -> "a>b" -> seconds
    out = [r for r in part.get("results") or [] if isinstance(r, dict) and r.get("id") and r.get("from") and r.get("to")]
    errors = []

    def keep():
        partial_keep(j["id"], {"answers": answers, "took": took, "results": list(out)})

    for i, m in enumerate(models):
        check_stop(j["id"])
        mine, mine_took = answers.setdefault(m["id"], {}), took.setdefault(m["id"], {})
        todo = [p for p in pairs if f"{p[0]}>{p[1]}" not in mine]
        if not todo:
            continue

        def say_m(msg, i=i, m=m):
            say((f"model {i + 1} of {len(models)}, " if len(models) > 1 else "") + f"{m.get('name', m['id'])}: {msg}")
        try:
            only_loaded(j["id"], [m["id"]], say_m)
            for k, (a, b) in enumerate(todo):
                check_stop(j["id"])
                say_m(f"{a} to {b} ({k + 1} of {len(todo)})")
                began, got, why = time.time(), [], ""
                phone_first(j["id"], say_m)
                while len(got) < len(texts[a]):
                    t = texts[a][len(got)]
                    try:
                        got.append(chat_once(m["id"], str(systems[b]), str(t.get("text", "")), TRANSLATE_ROOM, timeout=300, seed=seed, temperature=0))
                    except (Stopped, NightOver):
                        raise
                    except Exception as e:  # noqa: BLE001
                        check_stop(j["id"], False)
                        if taken_away(j["id"], [m["id"]], say_m):
                            continue  # the same text once more (2.9.42)
                        got.append("")
                        why = str(e)[:200]
                if not any(got):
                    raise RuntimeError(f"{a} to {b}: {why or 'no answer'}")
                mine[f"{a}>{b}"], mine_took[f"{a}>{b}"] = got, round(time.time() - began, 1)
                keep()
        except (Stopped, NightOver):
            raise
        except Exception as e:  # noqa: BLE001
            check_stop(j["id"], False)
            log(f"Translate test, {m.get('name')}: {e}")
            errors.append(f"{m.get('name', m['id'])}: {str(e)[:200]}")
    graded = {(r["id"], r["from"], r["to"]) for r in out}
    for g in [x for x in (judge, judge2) if x.get("id")]:
        mine = [(m, a, b) for m in models for (a, b) in pairs
                if (m["id"], a, b) not in graded and f"{a}>{b}" in answers.get(m["id"], {})
                and (judge2 if m["id"] == judge["id"] and judge2.get("id") else judge)["id"] == g["id"]]
        if not mine:
            continue
        gname = g.get("name", g["id"])

        def say_g(msg, gname=gname):
            say(f"{gname} grades: {msg}")
        try:
            only_loaded(j["id"], [g["id"]], say_g)
        except (Stopped, NightOver):
            raise
        except Exception as e:  # noqa: BLE001
            check_stop(j["id"], False)
            log(f"Translate test, the grader {gname}: {e}")
            errors.append(f"{gname} couldn't grade: {str(e)[:200]}")
            continue
        for k, (m, a, b) in enumerate(mine):
            check_stop(j["id"])
            say_g(f"{m.get('name', m['id'])}, {a} to {b} ({k + 1} of {len(mine)})")
            got = answers[m["id"]][f"{a}>{b}"]
            asked = [n for n, x in enumerate(got) if x]
            prompt = translate_grade_prompt(a, b, [(str(texts[a][n].get("text", "")), str(texts[a][n].get("key", "")), got[n]) for n in asked], str(s.get("grade_scale", "")))
            phone_first(j["id"], say_g)
            began, marks, why, tries = time.time(), [], "", 0
            while tries < 2:  # an answer without one readable mark is asked for once more
                tries += 1
                try:
                    marks = translate_marks(chat_once(g["id"], str(s.get("grade_system", "")), prompt, TRANSLATE_ROOM, timeout=300, seed=seed, temperature=0), len(asked))
                except (Stopped, NightOver):
                    raise
                except Exception as e:  # noqa: BLE001
                    check_stop(j["id"], False)
                    if taken_away(j["id"], [g["id"]], say_g):
                        tries -= 1
                        continue
                    marks, why = [], str(e)[:200]
                if any(x[0] is not None for x in marks):
                    break
            if not any(x[0] is not None for x in marks):
                errors.append(f"{m.get('name', m['id'])}, {a} to {b}: not graded ({why or 'no mark in the answer of ' + gname})")
                continue
            # An item the answer held no mark for is asked again by itself, once (2.9.39: 5 of 1,248 stayed without one).
            for k2, n in enumerate(asked):
                if k2 < len(marks) and marks[k2][0] is not None:
                    continue
                check_stop(j["id"])
                one = translate_grade_prompt(a, b, [(str(texts[a][n].get("text", "")), str(texts[a][n].get("key", "")), got[n])], str(s.get("grade_scale", "")))
                try:
                    again = translate_marks(chat_once(g["id"], str(s.get("grade_system", "")), one, TRANSLATE_ROOM, timeout=300, seed=seed, temperature=0), 1)[0]
                except (Stopped, NightOver):
                    raise
                except Exception:  # noqa: BLE001
                    check_stop(j["id"], False)
                    again = (None, "")
                marks = (marks + [(None, "")] * len(asked))[:len(asked)]
                marks[k2] = again
            by = dict(zip(asked, marks))
            out.append({"id": m["id"], "name": m.get("name", m["id"]), "from": a, "to": b,
                        # A text the model gave no translation for is a 0, without asking the grader.
                        "marks": [by[n][0] if n in by else 0.0 for n in range(len(got))], "whys": [by[n][1] if n in by else "no translation" for n in range(len(got))],
                        "texts": [x[:400] for x in got], "judge": gname, "judge_id": g["id"],
                        "took": took.get(m["id"], {}).get(f"{a}>{b}"), "graded_s": round(time.time() - began, 1)})
            graded.add((m["id"], a, b))
            keep()
    return {"results": out, "errors": errors}, f"{len(out)} of {len(models) * len(pairs)} directions graded"


RUNNERS = {"translate": run_translate, "reuse": run_reuse, "memory": run_memory, "temperature": run_temperature, "decision": run_decision, "speed": run_speed, "quality": run_quality, "image": run_image, "video": run_video,
           "music": run_music, "speech": run_speech, "chat": run_chat}


def npu_fault(since):
    """An NPU fault the Tiiny reported after [since] (seconds), with the models loaded then; None if none."""
    try:
        st = tiiny("/api/v1/npu/status", timeout=10)
        n = st.get("npu") or {}
        reason = n.get("reason") or n.get("failure")
        at = float(n.get("started_at") or 0)
        if not isinstance(reason, dict) or at <= 0:
            return None
        # New since [since] by when the agent first saw it, on the agent's own clock (2.9.23): the Tiiny's stamp was
        # compared with the agent's clock, and the Tiiny's clock is wrong right after a start. One the agent has
        # never seen is new right now, once the watcher has looked at this Tiiny (it notes a standing one at once).
        seen = fault_seen(at)
        if seen is None:
            watched = (TIINY_SEEN.get(_tiiny_url()) or {}).get("fault") is not None
            if not watched and at < since:
                return None  # the watcher hasn't looked yet: the old rule, for a fault dated before the job
            seen = time.time()
            fault_seen_note(at, seen)
        if seen >= since:
            return {"at": int(seen * 1000), "code": reason.get("code", ""), "message": reason.get("message", ""),
                    "models": sorted(running_ids()), "temp": hottest()}
    except Exception:
        pass
    return None
