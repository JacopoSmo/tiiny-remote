"""Tiiny Remote NAS agent, part: Running a job: start, stop, the night's end, the morning's tidying.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this. (Until 2.9.24 this stood at the end of
the decision test's part.)
"""
# noqa: F821 (names come from agent.py and the parts before this one)


RUNNERS = {"translate": run_translate, "reuse": run_reuse, "memory": run_memory, "temperature": run_temperature, "decision": run_decision, "speed": run_speed, "quality": quality_job, "image": run_image, "video": run_video,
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


# The models a job found loaded, handed on instead of loaded back (2.9.39): the next job starts at once and would only
# unload them again. 22 Dec 2026: seven models came back after a stopped job, the next job unloaded them in the same
# second, and a model still loading was pushed out by them. Kept in a file: a restart of the agent mustn't lose them.
HANDED_F = os.path.join(DATA, "handed.json")


def job_waits():
    """A queued job that could start right now: one for "now", or a night job of an app whose night shift is open
    with time enough left to start. None while the phone holds the Tiiny: then nothing starts at once."""
    if held():
        return False
    keep = getattr(CTX, "app", None)
    try:
        for j in jobs_all():
            if j.get("status") != "queued":
                continue
            if j.get("when") == "now":
                return True
            CTX.app = j.get("app", "normal")
            if night_open(config(), starting=True):
                return True
        return False
    finally:
        if keep is None:
            if hasattr(CTX, "app"):
                del CTX.app
        else:
            CTX.app = keep


def hand_on(before):
    with LOCK:
        save(HANDED_F, [m for m in before if isinstance(m, str)])


def take_handed():
    """The handed-on models, once: None when there are none."""
    with LOCK:
        b = load(HANDED_F, None)
        if b is not None:
            try:
                os.remove(HANDED_F)
            except OSError:
                pass
    return [m for m in b if isinstance(m, str)] if isinstance(b, list) else None


def handed_back():
    """The handed-on models come back once no job is left to take them (the waiting job was removed, say)."""
    if not os.path.exists(HANDED_F) or job_waits():
        return
    b = take_handed()
    if b is not None:
        log("No job is left to start at once: the models loaded before are loaded back")
        load_back(b)


def run_job(j):
    if not RUN_LOCK.acquire(timeout=DEADLINE_S):
        return  # an automation keeps the Tiiny busy: tried again in a moment
    # Let go whatever happens (2.9.4): a full disk while saving the job's state kept the Tiiny locked for every later
    # job and automation until the agent restarted.
    try:
        _run_job(j)
    finally:
        RUN_LOCK.release()


# The tests: their results carry the TiinyOS service version they ran on (2.9.41).
TEST_KINDS = {"decision", "memory", "quality", "reuse", "speed", "temperature", "translate"}


def service_version():
    """The TiinyOS service version, as the Tiiny's upgrade service says it (data.versions.current); "" if it doesn't."""
    try:
        o = tiiny("/upgrade/api/v2/device", timeout=8, retries=False)
        v = ((o.get("data") or {}).get("versions") or {}).get("current")
        return v.strip()[:40] if isinstance(v, str) else ""
    except Exception:  # noqa: BLE001 (a version is never worth a test)
        return ""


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
    began_on = ""
    if night:
        NIGHT_JOBS[jid] = app
    try:
        before = None
        if night:
            # The models loaded when the night shift began come back when it ends (night.json).
            with LOCK:
                nights = load(NIGHT_F, {})
            handed = take_handed()
            if app not in nights:
                try:
                    nights[app] = {"before": handed if handed is not None else sorted(running_ids()), "jobs": []}
                except Exception:
                    nights[app] = {"before": [], "jobs": []}
            elif handed:
                # A night already open keeps what was loaded when it began, and takes these on top.
                nights[app]["before"] = sorted(set(m for m in nights[app].get("before") or [] if isinstance(m, str)) | set(handed))
            nights[app]["jobs"].append(jid)
            with LOCK:
                save(NIGHT_F, nights)
        elif isinstance(cur.get("before"), list):
            # Begun before and cut off by a restart of the agent (2.9.12): the models loaded before its FIRST start come
            # back, not whatever the test had loaded when it was cut off.
            before = sorted(set(m for m in cur["before"] if isinstance(m, str)) | set(take_handed() or []))
            job_update(jid, before=before)
        else:
            try:
                handed = take_handed()
                before = handed if handed is not None else sorted(running_ids())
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
            if j["kind"] in TEST_KINDS:
                # From its first start: a test that goes on another night may have begun on an older version.
                began_on = cur["os"] if isinstance(cur.get("os"), str) else service_version()
                job_update(jid, os=began_on)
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
        if status != "queued" and began_on:
            # The same at its end: that version; updated meanwhile: blank (not known for each result). Not said at the
            # end (the Tiiny is busy): as at the start.
            result["os"] = began_on if service_version() in ("", began_on) else ""
        # How hot the Tiiny got meanwhile: a slow test on a hot Tiiny says little about the model.
        heat, JOB_HEAT["max"] = JOB_HEAT["max"], None
        if heat is not None:
            result["temp_max"] = round(heat, 1)
            summary += f" · hottest {heat:.0f} °C" + (f", waited {cooled // 60} min to cool first" if cooled >= 60 else "")
        # What made it (2.9.59): the app keeps it with the result in its Gallery. Only where one model makes the result.
        made_by = j.get("spec", {}).get("model") if isinstance(j.get("spec"), dict) else None
        if j.get("kind") in ("chat", "image", "video", "speech", "music") and isinstance(made_by, str) and made_by and isinstance(result, dict):
            result.setdefault("model", made_by)
        try:
            save(os.path.join(job_dir(jid), "result.json"), result)
        except OSError as e:
            status, summary = "failed", f"The result couldn't be saved on the NAS: {e}"
        # One line, with the job's number and kind; a stop reads as a stop, not as a failure.
        took = int(time.time() - started)
        name = job_words(jid, j)
        TAKEN.pop(jid, None)
        if status == "stopped" and JOB_STOP.get(jid) == "delete":
            # Taken out of the queue (✕, 2.9.42): its files go with it, so nothing "is kept".
            log(f"{name}: taken out of the queue by you after {took} s; what it had so far is deleted with it")
        elif status == "stopped":
            log(f"{name}: stopped by you after {took} s" + (f"; {kept_words(j.get('kind'), result)}" if kept_words(j.get("kind"), result) else ""))
        else:
            log(f"{name}: {status} ({took} s): {summary[:200]}")
        if before is not None:
            if job_waits():
                hand_on(before)
                log(f"{name}: its models aren't loaded back now; the next job starts at once and they come back after it")
            else:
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
            elif night and status != "queued":
                night_note(app, jid, j, status, summary)
        except OSError as e:
            log(f"Job {jid}: its state couldn't be saved ({e}); is the NAS's disk full?")
        JOB_STOP.pop(jid, None)
        with LOCK:
            JOB_CONNS.clear()


def night_note(app, jid, j, status, summary):
    """A night job that ended is noted in the night's record (2.9.26): the phone may bring it in and delete it here
    before the morning's report, which then still counts it (20 Dec: two finished, "0 job(s) finished", no push)."""
    with LOCK:
        nights = load(NIGHT_F, {})
        n = nights.get(app)
        if not isinstance(n, dict):
            return
        done = [d for d in (n.get("done") or []) if isinstance(d, dict) and d.get("id") != jid]
        done.append({"id": jid, "title": j.get("title") or "", "kind": j.get("kind") or "", "status": status,
                     "summary": summary})
        n["done"] = done
        save(NIGHT_F, nights)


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
    # Those noted when they ended count too, also once the phone has brought them in and deleted them here (2.9.26);
    # a job you took out with ✕ is never noted.
    # One sent again (🔄) that waits or runs now counts with those that wait, not as failed too (2.9.27).
    again = {j.get("id") for j in jobs_all() if j.get("status") in ("queued", "running")}
    noted = [d for d in (n.get("done") or []) if isinstance(d, dict) and d.get("id") and d["id"] not in again]
    ids = {d["id"] for d in noted}
    done = noted + [j for j in listed if j.get("status") not in ("queued", "running") and j.get("id") not in ids]
    if done:
        def sign(j):
            # A stop is a stop, not a failure.
            return {"done": "✓", "stopped": "■"}.get(j.get("status"), "✗")
        lines = [f"{sign(j)} {j.get('title') or j.get('kind')}: {j.get('summary', '')}" for j in done]
        if pending:
            lines.append(f"{many(len(pending), 'job')} didn't fit in the night: waiting for the next one.")
        add_run({"id": uuid.uuid4().hex[:12], "automation_id": "night-shift", "app": app, "name": "Night shift",
                 "at": int(time.time() * 1000), "ok": all(j.get("status") in ("done", "stopped") for j in done), "text": "\n".join(lines),
                 "where": "nas", "model": "", "steps": []})
        # The push says how many (2.9.6): a job's title and summary can tell what you asked or read, and a public ntfy
        # topic can be read by anyone who guesses it. The whole report is in Automate → Results.
        ok_n = sum(1 for j in done if j.get("status") == "done")
        notify("Night shift", f"{ok_n} of {many(len(done), 'job')} done" + (f", {len(pending)} waiting for the next night" if pending else "") +
               ". Tiiny Remote → Automate → Results has the report.")
    # Nothing finished (the only job removed, or all of them still waiting): no push and no "Nothing was done" result
    # in Automate (2.9.12); the log line below says it.
    with LOCK:
        nights = load(NIGHT_F, {})
        nights.pop(app, None)
        save(NIGHT_F, nights)
    log(f"Night shift of the {app} app ended: {many(len(done), 'job')} finished" + (f", {len(pending)} waiting for the next night" if pending else "")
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
