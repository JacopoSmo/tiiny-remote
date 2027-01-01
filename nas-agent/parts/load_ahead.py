"""Tiiny Remote NAS agent, part: Load ahead: models loaded shortly before the times the app learned.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

# --- load ahead: models loaded shortly before the times the app learned (Automatic) ---

PRELOADED = set()   # "app model YYYY-MM-DD HH" already tried, so each is tried once
PRELOAD_SLOW = {}   # model -> when its load was first seen unfinished; logged once after PRELOAD_PATIENCE_S
PRELOAD_PATIENCE_S = 8 * 60


def preload_tick():
    """Every 30 s. One model a tick, in the one load order (back_order, 2.9.19), and none while another is still loading (2.9.12: all of an
    hour's models were started at once, and a small one started into a nearly full NPU never loaded)."""
    if held():
        return  # the phone is using the Tiiny: no loading beside it now
    for app, cfg in configs().items():
        CTX.app = app
        p = cfg.get("preload") or {}
        if not p.get("on"):
            continue
        now = dt.datetime.now(zone())
        soon = now + dt.timedelta(minutes=10)
        key = f"{soon:%Y-%m-%d %H}"
        due = [e.get("model", "") for e in p.get("plan") or []
               if e.get("dow") == soon.isoweekday() and e.get("hour") == soon.hour and e.get("model") and f"{app} {e.get('model')} {key}" not in PRELOADED]
        if not due:
            continue
        # Busy now (a job, the phone): not marked, so it's tried again at the next tick within the hour (2.9.6:
        # it was marked tried, and a busy minute cost the whole hour).
        if RUN_LOCK.locked() or any(j.get("status") == "running" for j in jobs_all()):
            continue
        model = ""
        try:
            loaded = running_ids(max_age=60)
            loading = loaded - ready_ids()
            waited = [m for m in loading if time.time() - PRELOAD_SLOW.setdefault(m, time.time()) < PRELOAD_PATIENCE_S]
            for m in loading:
                if m not in waited and PRELOAD_SLOW.get(m, 0) > 0:
                    words = "; ".join(w for w in (instance_words(m), npu_memory_words()) if w)
                    log(f"Load ahead ({app}): {m.split('/')[-1]} isn't ready after {PRELOAD_PATIENCE_S // 60} min ({words}); going on with the next")
                    PRELOAD_SLOW[m] = -1.0  # said once; no longer waited for (time.time() - -1 is past any patience)
            for m in [m for m in PRELOAD_SLOW if m not in loading]:
                PRELOAD_SLOW.pop(m, None)
            if waited:
                continue  # one after the other: the next model at a later tick, when this one is ready
            model = back_order(due)[0]
            if model not in loaded:
                # Only into free room: never unloads anything (the app's rule for Automatic).
                code, plan = call_json("GET", f"/api/v1/models/{urllib.parse.quote(model, safe='')}/unload_candidate", timeout=30)
                if code < 300 and not plan.get("unload_required"):
                    code, o = call_json("POST", f"/api/v1/models/{urllib.parse.quote(model, safe='')}/launch", {"model_id": model}, timeout=120)
                    if code >= 300:
                        log(f"Load ahead ({app}): {model.split('/')[-1]} couldn't be started for {soon:%H}:00 ({error_text(o)})")
                    else:
                        log(f"Load ahead ({app}): loading {model.split('/')[-1]} for {soon:%H}:00")
                        RUNNING_SEEN.clear()  # the next tick asks afresh, and sees this one loading
                elif code < 300:
                    log(f"Load ahead ({app}): no free room for {model.split('/')[-1]} at {soon:%H}:00; nothing is unloaded for it")
        except Exception as e:
            log(f"Load ahead ({app}) failed: {e}")
        finally:
            if model:
                PRELOADED.add(f"{app} {model} {key}")
            # Only this hour's marks matter: older ones go (one per app, model and hour otherwise piled up).
            hour = soon.strftime("%Y-%m-%d %H")
            PRELOADED.intersection_update({m for m in PRELOADED if m.endswith(hour)})


def worker():
    """The jobs' loop: the next job, then the night's end and load ahead, at least every 30 s."""
    while True:
        JOB_WAKE.wait(30)
        JOB_WAKE.clear()
        try:
            j = next_job()
            if j:
                run_job(j)
                JOB_WAKE.set()  # straight on to the next one
            else:
                handed_back()
            with LOCK:
                apps = list(load(NIGHT_F, {}).keys())
            for app in apps:
                morning(app)
            preload_tick()
            tidy_jobs()
        except Exception:
            log(traceback.format_exc(limit=3))


def new_job(spec_in):
    """A job from the app: checked, stored and woken; returns its record (or raises ValueError)."""
    if not isinstance(spec_in, dict):
        raise ValueError("a job must be a JSON object")
    kind = spec_in.get("kind")
    if kind not in JOB_KINDS:
        raise ValueError("unknown kind of job")
    when = spec_in.get("when", "now")
    if when not in ("now", "night"):
        raise ValueError("when must be now or night")
    jid = spec_in.get("id") or uuid.uuid4().hex[:12]
    if not isinstance(jid, str) or not JOB_ID.fullmatch(jid):
        raise ValueError("bad job id")  # a number passed the pattern and then broke the job's folder (2.9.12)
    spec = spec_in.get("spec")
    if not isinstance(spec, dict):
        raise ValueError("spec must be an object")
    # "about": what the job will do, in words the app wrote (which models, for what, with what prompt), shown when a
    # queue entry is tapped (agent 2.5.3).
    j = {"id": jid, "app": CTX.app, "kind": kind, "when": when, "title": str(spec_in.get("title", kind))[:120],
         "about": str(spec_in.get("about", ""))[:4000],
         "status": "queued", "created": int(time.time() * 1000), "progress": "", "summary": "", "files": []}
    with LOCK:
        lst = load(JOBS_F, [])
        if any(x.get("id") == jid for x in lst):
            raise ValueError("a job with this id exists")
        if sum(1 for x in lst if x.get("status") == "queued") >= 50:
            raise ValueError("the queue is full (50 jobs)")
        # The spec (it can hold long texts and pictures) in the job's own file, not in jobs.json (agent 2.7.0).
        job_dir(jid)  # its folder: made here, never by reading
        save(spec_path(jid), spec)
        lst.append(j)
        save(JOBS_F, lst)
    JOB_WAKE.set()
    log(f"Job {jid} ({kind}, {when}) queued by the {CTX.app} app")
    return j


def public_job(j):
    """A job as the app sees it in lists: without its spec (that can hold long texts and images), with its progress."""
    out = {k: v for k, v in j.items() if k != "spec"}
    if j.get("id") in PROGRESS:
        out["progress"] = PROGRESS[j["id"]]
    return out


def spec_path(jid):
    """Where a job's spec lives (the folder is made by new_job, not by reading)."""
    return os.path.join(JOBS_DIR, jid, "spec.json")


def load_spec(j):
    """A job's spec, from its own file (agent 2.7.0; move_specs moved older ones there at start)."""
    try:
        with open(spec_path(j["id"]), encoding="utf-8") as f:
            return json.load(f)
    except (OSError, ValueError):
        raise RuntimeError("the job's spec is missing (send it again)")


def move_specs():
    """Specs kept in jobs.json by an older agent moved to their own files, once at start."""
    with LOCK:
        lst = load(JOBS_F, [])
        moved = 0
        for j in lst:
            if isinstance(j.get("spec"), dict):
                job_dir(j["id"])
                save(spec_path(j["id"]), j.pop("spec"))
                moved += 1
        if moved:
            save(JOBS_F, lst)
    if moved:
        log(f"Jobs: {many(moved, 'job spec')} moved out of the list into files")


def stop_job(jid, now, answer=False):
    """Stop: between steps, or [now]. [answer] (2.9.5, ⏩ Answer now): a chat job writing right now ends its answer
    with what it has, and the job finishes as done."""
    with LOCK:
        lst = load(JOBS_F, [])
        j = next((x for x in lst if x.get("id") == jid and x.get("app", "normal") == CTX.app), None)
        if not j:
            return False
        if j.get("status") == "queued":
            j.update(status="stopped", summary="Taken out of the queue.", finished=int(time.time() * 1000))
            save(JOBS_F, lst)
            return True
        # Read under the same lock as run_job sets it: a job that is just starting isn't taken for a left-over.
        mine = CURRENT_JOB["id"] == jid
    if j.get("status") == "running" and not mine:
        # Marked running but nothing runs it (left over): stopped at once.
        job_update(jid, status="stopped", summary="Stopped (it wasn't running anymore).", finished=int(time.time() * 1000))
        return True
    if j.get("status") == "running" and answer:
        # Only a chat job that writes one answer (not review rounds, not tests: a cut answer would spoil a grade),
        # and never over a Stop already asked for.
        try:
            spec = load_spec(j) or {}
        except RuntimeError:
            spec = {}
        if j.get("kind") != "chat" or isinstance(spec.get("rounds"), list):
            return "not-chat"
        JOB_STOP.setdefault(jid, "answer")
        return True
    if j.get("status") == "running":
        JOB_STOP[jid] = "now" if now else "step"
        if now:
            with LOCK:
                conns = list(JOB_CONNS)
            for c in conns:
                try:
                    if c.sock:
                        c.sock.shutdown(socket.SHUT_RDWR)
                except OSError:
                    pass
    return True


def run_now(jid):
    """A queued night job runs now instead (agent 2.6.9): its time becomes "now" and the worker wakes."""
    with LOCK:
        lst = load(JOBS_F, [])
        j = next((x for x in lst if x.get("id") == jid and x.get("app", "normal") == CTX.app), None)
        if not j or j.get("status") != "queued":
            return False
        j["when"] = "now"
        save(JOBS_F, lst)
    log(f"Job {jid}: runs now (asked in the app)")
    JOB_WAKE.set()
    return True


def retry_job(jid):
    """A failed or stopped job queued again as it was (same kind, spec and time: now or tonight)."""
    with LOCK:
        lst = load(JOBS_F, [])
        j = next((x for x in lst if x.get("id") == jid and x.get("app", "normal") == CTX.app), None)
        if not j or j.get("status") not in ("failed", "stopped"):
            return False
        j.update(status="queued", progress="", summary="", started=0, finished=0, files=[], fault=False,
                 created=int(time.time() * 1000), restarts=0)
        save(JOBS_F, lst)
        JOB_STOP.pop(jid, None)  # a stop that came as it ended doesn't stop the new try
    try:
        os.remove(os.path.join(JOBS_DIR, jid, "result.json"))
    except OSError:
        pass
    log(f"Job {jid}: queued again")
    JOB_WAKE.set()
    return True


def delete_job(jid):
    """Removes a finished or queued job and its files (a running one is stopped first)."""
    with LOCK:
        lst = load(JOBS_F, [])
        j = next((x for x in lst if x.get("id") == jid and x.get("app", "normal") == CTX.app), None)
        if not j:
            return False
        if j.get("status") != "running":
            lst.remove(j)
            save(JOBS_F, lst)
    if j.get("status") == "running":
        # Stopped now and removed when it has ended (run_job's finally), so it isn't brought in as "Stopped".
        stop_job(jid, True)  # stops it now (and closes its connections)
        with LOCK:
            # Still running: removed by run_job's finally when it ends. Ended meanwhile, or a left-over: removed here.
            if CURRENT_JOB["id"] == jid:
                JOB_STOP[jid] = "delete"
                return True
            JOB_STOP.pop(jid, None)
        with LOCK:
            lst = load(JOBS_F, [])
            save(JOBS_F, [x for x in lst if x.get("id") != jid])
        remove_job_files(jid)
        return True
    remove_job_files(jid)
    return True
