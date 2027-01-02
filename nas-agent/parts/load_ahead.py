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
