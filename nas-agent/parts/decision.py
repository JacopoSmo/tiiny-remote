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
        code, o = call_json("POST", "/v1/systemone", body, 30)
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
    out = []
    if not qs:
        return {"results": out}, "no questions"
    for i, m in enumerate(models):
        check_stop(j["id"])
        kind = m.get("kind", "chat")

        def say_m(msg, i=i):
            say(f"model {i + 1} of {len(models)}, {msg}" if len(models) > 1 else msg)
        try:
            only_loaded(j["id"], [m["id"]], say_m)
        except (Stopped, NightOver):
            raise
        except Exception as e:
            log(f"Decision test, {m.get('name')}: couldn't load ({e})")
            # Shown as not answered, so the app lists it rather than leaving it out.
            gone = {"id": m["id"], "name": m.get("name", m["id"]), "kind": kind, "right": 0, "asked": len(qs),
                    "failed": len(qs), "easy": -1, "wrong": -1}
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
    return {"results": out}, f"{len(out)} of {len(models)} models tested"


RUNNERS = {"decision": run_decision, "speed": run_speed, "quality": run_quality, "image": run_image, "video": run_video,
           "music": run_music, "speech": run_speech, "chat": run_chat}


def npu_fault(since):
    """An NPU fault the Tiiny reported after [since] (seconds), with the models loaded then; None if none."""
    try:
        st = tiiny("/api/v1/npu/status", timeout=10)
        n = st.get("npu") or {}
        reason = n.get("reason") or n.get("failure")
        at = float(n.get("started_at") or 0)
        if isinstance(reason, dict) and at >= since:
            return {"at": int(at * 1000), "code": reason.get("code", ""), "message": reason.get("message", ""),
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
        else:
            try:
                before = sorted(running_ids())
            except Exception:
                before = None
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
        except Stopped:
            result, summary, status = {}, "Stopped.", "stopped"
        except NightOver:
            result, summary, status = {}, "The night ended before it finished: it starts again the next night.", "queued"
        except Exception as e:
            result, summary, status = {}, str(e) if isinstance(e, RuntimeError) else f"{e.__class__.__name__}: {e}", "failed"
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
        log(f"Job {jid}: {status} ({int(time.time() - started)} s): {summary[:200]}")
        if before is not None:
            load_back(before)
    finally:
        # Always the final state, even when something above failed (a full disk): never "running" for good.
        # Read and let go in one step with delete_job: a ✕ now is either seen here or removes the job itself.
        with LOCK:
            deleting = JOB_STOP.get(jid) == "delete"
            CURRENT_JOB["id"] = None
        NIGHT_JOBS.pop(jid, None)
        try:
            if status == "queued":
                job_update(jid, status="queued", started=0, progress="", summary=summary)
            else:
                job_update(jid, status=status, finished=int(time.time() * 1000), progress="", summary=summary,
                           files=result.get("files", []), fault=bool(fault))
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
    done = [j for j in jobs_all() if j.get("id") in set(n.get("jobs") or [])]
    lines = [f"{'✓' if j.get('status') == 'done' else '✗'} {j.get('title') or j.get('kind')}: {j.get('summary', '')}" for j in done]
    if pending:
        lines.append(f"{len(pending)} job(s) didn't fit in the night: they wait for the next one.")
    text = "\n".join(lines) or "Nothing was done."
    add_run({"id": uuid.uuid4().hex[:12], "automation_id": "night-shift", "app": app, "name": "Night shift",
             "at": int(time.time() * 1000), "ok": all(j.get("status") == "done" for j in done), "text": text,
             "where": "nas", "model": "", "steps": []})
    # The push says how many (2.9.6): a job's title and summary can tell what you asked or read, and a public ntfy
    # topic can be read by anyone who guesses it. The whole report is in Automate → Results.
    ok_n = sum(1 for j in done if j.get("status") == "done")
    notify("Night shift", f"{ok_n} of {len(done)} job(s) done" + (f", {len(pending)} wait for the next night" if pending else "") +
           ". Tiiny Remote → Automate → Results has the report.")
    with LOCK:
        nights = load(NIGHT_F, {})
        nights.pop(app, None)
        save(NIGHT_F, nights)
    log(f"Night shift of the {app} app ended: {len(done)} job(s)")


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
