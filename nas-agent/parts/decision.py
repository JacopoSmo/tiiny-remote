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
        secs, sent = [], []
        for k, (q, want) in enumerate(qs):
            check_stop(j["id"])
            say_m(f"{m.get('name')}: question {k + 1} of {len(qs)}")
            t0 = time.monotonic()
            try:
                got, easy = decide_depth(m["id"], kind, q, s)
            except (Stopped, NightOver):
                raise
            except Exception as e:
                check_stop(j["id"], False)  # "Stop now" cuts the request: a stop, not a failure (2.9.12)
                answered += isinstance(e, NoRating)
                # Said once a model (12 lines of the same say nothing more).
                if not logged:
                    logged = True
                    log(f"Decision test, {m.get('name')}: {e}")
                got, easy = None, False
            secs.append(time.monotonic() - t0)
            sent.append(easy)
            if got is None:
                failed += 1
            elif got == want:
                right += 1
        low = [k for k, (_q, w) in enumerate(qs) if w == "low"]
        r = {"id": m["id"], "name": m.get("name", m["id"]), "kind": kind, "right": right, "asked": len(qs),
             "median": sorted(secs)[len(secs) // 2], "failed": failed, "answered": answered,
             # How it was asked: the app keeps results asked another way apart (they don't compare).
             "v": int(s.get("method", 1)) if isinstance(s.get("depth_user"), str) else 1,
             "easy": sum(1 for k in low if sent[k]) if kind == "classify" else -1,
             "wrong": sum(1 for k, (_q, w) in enumerate(qs) if w != "low" and sent[k]) if kind == "classify" else -1}
        if isinstance(m.get("npu"), (int, float)):
            r["npu"] = m["npu"]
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
    """The two conversations for one loaded model: the four requests each, as far as they go (as TempTest.measure)."""
    question, right = str(s.get("question", "")), str(s.get("right", ""))
    names = [str(x) for x in (s.get("phases") or ["Short question", "Long conversation"])][:2]
    think, answer = float(m.get("think", 0.93)), float(m.get("answer", 0.7))
    phases = []
    for name, before in zip(names, ["", str(s.get("filler", "")) + "\n\n"]):
        q = before + question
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
            only_loaded(j["id"], [m["id"]], say_m)
            r["phases"] = temp_model(j["id"], m, s, say_m)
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


RUNNERS = {"temperature": run_temperature, "decision": run_decision, "speed": run_speed, "quality": run_quality, "image": run_image, "video": run_video,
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


CURRENT_JOB = {"id": None}  # the job this agent is running right now (None: none)


def requeue_interrupted():
    """Jobs left "running" by an agent that stopped (restart, update: 5 Dec, a quality test stuck at "task 3 of 8" for
    hours, which no ✕ could stop) are queued again from the start, and said so."""
    with LOCK:
        lst = load(JOBS_F, [])
        hit = [j for j in lst if j.get("status") == "running"]
        for j in hit:
            # Interrupted three times (a job that takes the agent down with it, out of memory say): failed, not a loop.
            j["restarts"] = j.get("restarts", 0) + 1
            if j["restarts"] > 2:
                j.update(status="failed", progress="", finished=int(time.time() * 1000),
                         summary="Interrupted by the agent's restart three times: not started again.")
            else:
                j.update(status="queued", progress="", started=0)
        if hit:
            save(JOBS_F, lst)
    for j in hit:
        log(f"Job {j['id']} ({j.get('kind')}): interrupted by the agent's restart; "
            + ("failed (three times)" if j["status"] == "failed" else "queued again"))


def stopped_result(jid, j):
    """A stop isn't a failure, and what the test has so far isn't thrown away (2.9.12)."""
    result = dict(partial_of(jid))
    kept = kept_words(j.get("kind"), result)
    return result, "Stopped by you" + (f": {kept}." if kept else "."), "stopped"


def run_job(j):
    if not RUN_LOCK.acquire(timeout=DEADLINE_S):
        return  # an automation keeps the Tiiny busy: tried again in a moment
    # Let go whatever happens (2.9.4): a full disk while saving the job's state kept the Tiiny locked for every later
    # job and automation until the agent restarted.
    try:
        _run_job(j)
    finally:
        RUN_LOCK.release()


def _run_job(j):
    jid, app = j["id"], j.get("app", "normal")
    CTX.app = app
    started = time.time()
    # Stopped or deleted while it waited for the Tiiny: not run (2.7.1). Marked running in the same step.
    with LOCK:
        lst = load(JOBS_F, [])
        cur = next((x for x in lst if x.get("id") == jid), None)
        if not cur or cur.get("status") != "queued":
            return
        CURRENT_JOB["id"] = jid
        JOB_STOP.pop(jid, None)
        PROGRESS.pop(jid, None)
        cur.update(status="running", started=int(started * 1000), progress="")
        save(JOBS_F, lst)
    bump("jobs", app)
    with LOCK:
        # As it is now: "Run now" may have changed a night job while it waited.
        night = cur.get("when") == "night"
    PROGRESS[jid] = "starting"
    status, summary, result, fault = "failed", "The agent stopped this job unexpectedly.", {}, None
    if night:
        NIGHT_JOBS[jid] = app
    try:
        before = None
        if night:
            # The models loaded when the night shift began come back when it ends (night.json).
            with LOCK:
                nights = load(NIGHT_F, {})
            if app not in nights:
                try:
                    nights[app] = {"before": sorted(running_ids()), "jobs": []}
                except Exception:
                    nights[app] = {"before": [], "jobs": []}
            nights[app]["jobs"].append(jid)
            with LOCK:
                save(NIGHT_F, nights)
        elif isinstance(cur.get("before"), list):
            # Begun before and cut off by a restart of the agent (2.9.12): the models loaded before its FIRST start come
            # back, not whatever the test had loaded when it was cut off.
            before = [m for m in cur["before"] if isinstance(m, str)]
        else:
            try:
                before = sorted(running_ids())
                job_update(jid, before=before)
            except Exception:
                before = None
        JOB_BEFORE[jid] = before if before is not None else (load(NIGHT_F, {}).get(app) or {}).get("before") or []
        log(f"Job {jid} ({j.get('kind')}, {app}): started")

        def say(msg):
            job_update(jid, progress=msg)
        JOB_HEAT["max"] = hottest()
        cooled = 0
        try:
            cooled = cool_down(jid, say)
            j = dict(j, spec=load_spec(j))
            result, summary = RUNNERS[j["kind"]](j, say)
            status = "done"
            partial_drop(jid)
        except Stopped:
            result, summary, status = stopped_result(jid, j)
        except NightOver:
            kept = kept_words(j.get("kind"), partial_of(jid))
            result, status = {}, "queued"
            summary = "The night ended before it finished: it goes on the next night" + (f" ({kept})." if kept else ".")
        except Exception as e:
            if JOB_STOP.get(jid) in ("now", "delete"):
                # "Stop now" cuts the running request, which then fails wherever it happens to be: every kind of job
                # comes by here, so a stop is a stop in all of them (2.9.12).
                result, summary, status = stopped_result(jid, j)
            else:
                result = dict(partial_of(jid))
                kept = kept_words(j.get("kind"), result)
                summary, status = str(e) if isinstance(e, RuntimeError) else f"{e.__class__.__name__}: {e}", "failed"
                if kept:
                    summary += f" ({kept})"
                if not isinstance(e, RuntimeError):
                    log(traceback.format_exc(limit=3))
        fault = npu_fault(started)
        if fault:
            result["fault"] = fault
        # How hot the Tiiny got meanwhile: a slow test on a hot Tiiny says little about the model.
        heat, JOB_HEAT["max"] = JOB_HEAT["max"], None
        if heat is not None:
            result["temp_max"] = round(heat, 1)
            summary += f" · hottest {heat:.0f} °C" + (f", waited {cooled // 60} min to cool first" if cooled >= 60 else "")
        try:
            save(os.path.join(job_dir(jid), "result.json"), result)
        except OSError as e:
            status, summary = "failed", f"The result couldn't be saved on the NAS: {e}"
        # One line, with the job's name; a stop reads as a stop, not as a failure.
        took = int(time.time() - started)
        name = j.get("title") or j.get("kind") or jid
        if status == "stopped":
            log(f"\"{name}\": stopped by you after {took} s" + (f"; {kept_words(j.get('kind'), result)}" if kept_words(j.get("kind"), result) else ""))
        else:
            log(f"Job {jid} (\"{name}\"): {status} ({took} s): {summary[:200]}")
        if before is not None:
            load_back(before, lambda m: job_update(jid, progress=m))
    finally:
        # Always the final state, even when something above failed (a full disk): never "running" for good.
        # Read and let go in one step with delete_job: a ✕ now is either seen here or removes the job itself.
        with LOCK:
            deleting = JOB_STOP.get(jid) == "delete"
            CURRENT_JOB["id"] = None
        NIGHT_JOBS.pop(jid, None)
        JOB_BEFORE.pop(jid, None)
        try:
            if status == "queued":
                job_update(jid, status="queued", started=0, progress="", summary=summary)
            else:
                job_update(jid, status=status, finished=int(time.time() * 1000), progress="", summary=summary,
                           files=result.get("files", []), fault=bool(fault), before=None)
            if deleting:
                with LOCK:
                    lst = load(JOBS_F, [])
                    save(JOBS_F, [x for x in lst if x.get("id") != jid])
                remove_job_files(jid)
        except OSError as e:
            log(f"Job {jid}: its state couldn't be saved ({e}); is the NAS's disk full?")
        JOB_STOP.pop(jid, None)
        with LOCK:
            JOB_CONNS.clear()


def morning(app):
    """When an app's night jobs are all done, or its window has closed: its models back, a report as one notice, and
    one result in Automate."""
    with LOCK:
        nights = load(NIGHT_F, {})
    n = nights.get(app)
    if not n:
        return
    CTX.app = app
    pending = [j for j in jobs_all() if j.get("app", "normal") == app and j.get("when") == "night" and j.get("status") in ("queued", "running")]
    if pending and night_open(config()):
        return
    load_back(n.get("before") or [])
    listed = [j for j in jobs_all() if j.get("id") in set(n.get("jobs") or [])]
    # Finished this night: a job cut off by the night's end waits again and is counted with those that wait (2.9.12).
    done = [j for j in listed if j.get("status") not in ("queued", "running")]
    if done:
        def sign(j):
            # A stop is a stop, not a failure.
            return {"done": "✓", "stopped": "■"}.get(j.get("status"), "✗")
        lines = [f"{sign(j)} {j.get('title') or j.get('kind')}: {j.get('summary', '')}" for j in done]
        if pending:
            lines.append(f"{len(pending)} job(s) didn't fit in the night: they wait for the next one.")
        add_run({"id": uuid.uuid4().hex[:12], "automation_id": "night-shift", "app": app, "name": "Night shift",
                 "at": int(time.time() * 1000), "ok": all(j.get("status") in ("done", "stopped") for j in done), "text": "\n".join(lines),
                 "where": "nas", "model": "", "steps": []})
        # The push says how many (2.9.6): a job's title and summary can tell what you asked or read, and a public ntfy
        # topic can be read by anyone who guesses it. The whole report is in Automate → Results.
        ok_n = sum(1 for j in done if j.get("status") == "done")
        notify("Night shift", f"{ok_n} of {len(done)} job(s) done" + (f", {len(pending)} wait for the next night" if pending else "") +
               ". Tiiny Remote → Automate → Results has the report.")
    # Nothing finished (the only job removed, or all of them still waiting): no push and no "Nothing was done" result
    # in Automate (2.9.12); the log line below says it.
    with LOCK:
        nights = load(NIGHT_F, {})
        nights.pop(app, None)
        save(NIGHT_F, nights)
    log(f"Night shift of the {app} app ended: {len(done)} job(s) finished" + (f", {len(pending)} wait for the next night" if pending else "")
        + ("" if done else "; nothing to report, so no notice"))


def tidy_jobs():
    """Finished jobs fetched by the app are deleted by it; anything left two weeks is cleared here."""
    cutoff = (time.time() - JOB_KEEP_S) * 1000
    with LOCK:
        lst = load(JOBS_F, [])
        keep = [j for j in lst if j.get("status") in ("queued", "running") or (j.get("finished") or j.get("created", 0)) > cutoff]
        gone = [j["id"] for j in lst if j not in keep]
        apps = {j.get("app") for j in lst if j not in keep}
        if gone:
            save(JOBS_F, keep)
    for jid in gone:
        remove_job_files(jid)
    for a in apps:
        bump("jobs", a)


def remove_job_files(jid):
    if JOB_ID.fullmatch(jid or ""):
        shutil.rmtree(os.path.join(JOBS_DIR, jid), ignore_errors=True)
