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
