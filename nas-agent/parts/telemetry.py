"""Tiiny Remote NAS agent, part: Telemetry: the Tiiny's load and heat, its faults, and what models were seen to take.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

# ---------- Telemetry (2.9.11): the Tiiny's load and heat, once a minute, kept 7 days ----------

TELEMETRY_F = os.path.join(DATA, "telemetry.jsonl")
TELEMETRY_KEEP_S = 7 * 24 * 3600
TELEMETRY = {"rows": None, "pruned": 0, "fails": 0, "since": 0, "pause": 0}
TELEMETRY_LOCK = threading.Lock()
# A row: [time, hottest °C, NPU %, NPU memory %, CPU %, RAM %, models loaded, NPU watts]; None where it wasn't read.
# "w" (2.9.12) is the Tiiny's own power_w: empty on today's TiinyOS, recorded from the day it is filled. The app reads
# the columns by name, so an older app isn't troubled by it.
TELEMETRY_COLS = ("t", "hot", "npu", "npu_mem", "cpu", "ram", "models", "w")


TELEMETRY_DUE_LOCK = threading.Lock()


def telemetry_round(now=None, status=None):
    """A row when one is due (2.9.21): every 15 s while the NPU is busy, once a minute when it idles. "Busy" is the rule
    the temperatures are read by (temp_pause), so every curve of the graph has the pace of the readings. Asked by the
    watcher's loop (once a minute) and the temperatures' loop (at their pace); whichever comes first writes the row.
    [status]: the Tiiny's status the caller has just read (2.9.22), used instead of asking again. True when a row was
    asked for."""
    now = time.time() if now is None else now
    need = TEMP_BUSY_S - 3 if temp_pause() <= TEMP_BUSY_S else 55
    if status is None:
        # Nothing loaded for a while (2.9.23): a row only when the status may be asked, once in 5 minutes.
        try:
            cs = configs()
            app = next((a for a in sorted(cs, key=lambda a: (a != "normal", a)) if ((cs[a] or {}).get("tiiny") or {}).get("url")), None)
            if app is not None and not status_due(((cs[app].get("tiiny") or {}).get("url") or "").strip(), now):
                return False
        except Exception:  # noqa: BLE001 (can't tell: as before)
            pass
    with TELEMETRY_DUE_LOCK:
        if now - TELEMETRY.get("last", 0) < need:
            return False
        TELEMETRY["last"] = now
    telemetry_tick(status) if status is not None else telemetry_tick()
    return True


def telemetry_rows():
    """The rows kept, read from the file once (a damaged line is skipped)."""
    with TELEMETRY_LOCK:
        if TELEMETRY["rows"] is None:
            rows, floor = [], time.time() - TELEMETRY_KEEP_S
            try:
                with open(TELEMETRY_F, encoding="utf-8") as f:
                    for line in f:
                        try:
                            r = json.loads(line)
                            # Rows written before a column was added are filled up with "not read".
                            if isinstance(r, list) and 7 <= len(r) <= len(TELEMETRY_COLS) and r[0] > floor:
                                rows.append(r + [None] * (len(TELEMETRY_COLS) - len(r)))
                        except ValueError:
                            pass
            except OSError:
                pass
            TELEMETRY["rows"] = rows
        return TELEMETRY["rows"]


MEM_F = os.path.join(DATA, "memory.json")
MEM_IDLE = {}   # the Tiiny's address -> (used MB, models loaded, when): the last reading with no model at work for this agent
MEM_NOW = {}    # the Tiiny's address -> (model, the highest rise in MB) of the work going on
MEM_KEEP = 5    # rises kept per model; the middle one is what the app is told
MEM_IDLE_S = 30 * 60


def mem_learn(used, total, loaded=None, now=None):
    """What a model takes more of the NPU's memory while it works than while it only sits loaded (2.9.31), from the
    telemetry's reading (one a minute, no request more). Tiiny support, 16 Dec 2026: flux-3-image-klein registers
    22% and takes about 35% from its first image on; 22 Dec: Qwen-Image-2.1 left the reading at 6.2 GB when it
    loaded and stood at 18.9 GB while it made an image. A rise is kept only where it can be told whose it is: one
    model at work for this agent, the same models loaded as at the last reading with none at work ([loaded]: asked
    of the Tiiny here, at most 10 s old, so a model loaded in between isn't counted to the one at work), and that
    reading no older than half an hour. What another program does on the Tiiny meanwhile isn't known here, so the middle of
    the last five rises is what counts, not one."""
    if not isinstance(used, (int, float)) or isinstance(used, bool) or not isinstance(total, (int, float)) or not total:
        return
    now = now or time.time()
    if loaded is None:
        loaded = frozenset(running_ids(max_age=10))
    with LOCK:
        for c in [c for c in AT_WORK if c.sock is None]:
            AT_WORK.pop(c, None)
        at_work = set(AT_WORK.values())
    key = _tiiny_url()
    if not at_work:
        done = MEM_NOW.pop(key, None)
        if done and done[1] > 0:
            with KEPT_LOCK:
                kept = load(MEM_F, {})
                e = kept.get(done[0]) if isinstance(kept.get(done[0]), dict) else {}
                kept[done[0]] = {"rises": ([round(done[1])] + [x for x in e.get("rises") or [] if isinstance(x, (int, float))])[:MEM_KEEP],
                                 "total": round(float(total)), "at": int(now * 1000)}
                save(MEM_F, kept)
        MEM_IDLE[key] = (float(used), loaded, now)
        return
    idle = MEM_IDLE.get(key)
    if len(at_work) != 1 or idle is None or idle[1] != loaded or now - idle[2] > MEM_IDLE_S:
        MEM_NOW.pop(key, None)  # can't be told whose it is: nothing is kept of this piece of work
        MEM_IDLE.pop(key, None)
        return
    model = next(iter(at_work))
    cur = MEM_NOW.get(key)
    rise = float(used) - idle[0]
    MEM_NOW[key] = (model, max(rise, cur[1]) if cur and cur[0] == model else rise)


def mem_learnt():
    """For the app (/status): model id -> {"rise_mb": the middle of the kept rises, "n": how many, "total_mb"}."""
    out = {}
    for m, e in (load(MEM_F, {}) or {}).items():
        rises = sorted(x for x in (e.get("rises") or []) if isinstance(x, (int, float))) if isinstance(e, dict) else []
        if rises and e.get("total"):
            out[m] = {"rise_mb": rises[len(rises) // 2], "n": len(rises), "total_mb": e["total"], "at": e.get("at", 0)}
    return out


VERSIONS_F = os.path.join(DATA, "versions.json")
VERSIONS_EVERY_S = 30 * 60
VERSIONS_SEEN = {"at": 0.0}


def versions_changed(kept, now):
    """The models whose version isn't the one kept for them (a model seen for the first time is none of them)."""
    return sorted(m for m, v in now.items() if v and kept.get(m) and kept[m] != v)


def versions_check(now=None):
    """A model's kept figures start afresh when the Tiiny lists another version of it (2.9.37): its loading times
    (loads.json) and what it takes at work (memory.json). 22 Dec 2026: the updated Qwen-Image-2.1 made an image in
    133 s where the version before took 205 s, and registers 63% of the NPU, before 52%: figures of the old version
    say nothing about the new one. Asked every half hour (the list the room reckoning reads anyway). Once, the first
    time: everything kept starts afresh, because no figure so far has a version with it."""
    now = now or time.time()
    if now - VERSIONS_SEEN["at"] < VERSIONS_EVERY_S:
        return []
    VERSIONS_SEEN["at"] = now - VERSIONS_EVERY_S + 300  # no answer: asked again in five minutes
    listed = {}
    for x in tiiny("/api/v1/models/", timeout=30).get("data") or []:
        if isinstance(x, dict) and (x.get("id") or x.get("model_id")) and isinstance(x.get("version_label"), str) and x["version_label"].strip():
            listed[x.get("id") or x.get("model_id")] = x["version_label"].strip()
    VERSIONS_SEEN["at"] = now
    if not listed:
        return []
    kept = load(VERSIONS_F, None)
    if not isinstance(kept, dict):
        with KEPT_LOCK:
            save(LOADS_F, {})
            save(MEM_F, {})
        save(VERSIONS_F, listed)
        log("Kept loading times and memory figures start afresh once (2.9.37): none of them had its model's version with it. "
            "From now on a model's figures start afresh when the Tiiny lists another version of it.")
        return []
    changed = versions_changed(kept, listed)
    if changed:
        with KEPT_LOCK:
            loads, mem = load(LOADS_F, {}) or {}, load(MEM_F, {}) or {}
            for m in changed:
                loads.pop(m, None)
                mem.pop(m, None)
            save(LOADS_F, loads)
            save(MEM_F, mem)
        for m in changed:
            log(f"{m.split('/')[-1]} was updated (version {kept[m]} → {listed[m]}): its loading times and memory figures start afresh")
    if changed or any(m not in kept for m in listed):
        save(VERSIONS_F, {**kept, **listed})
    return changed


def telemetry_sample(status=None):
    """One reading of the Tiiny's own status (read-only, one short request) with the temperatures already read.
    [status]: a reading the caller made a moment ago; the Tiiny isn't asked again then."""
    t = int(time.time())
    hot = None
    if TEMPS["state"] == "ready" and t - TEMPS["at"] < 3 * TEMP_EVERY_S and TEMPS["now"]:
        hot = max(TEMPS["now"].values())
    s = status if isinstance(status, dict) else npu_status(8)
    dev = (s.get("devices") or [{}])[0] if isinstance(s.get("devices"), list) and s.get("devices") else {}

    def num(v):
        return round(float(v), 1) if isinstance(v, (int, float)) and not isinstance(v, bool) else None
    # The Tiiny's own temperature wins over the one read over SSH, once its status carries one (2.9.12).
    if num(dev.get("temp_c")) is not None:
        hot = dev["temp_c"]
    total = dev.get("mem_total_mb")
    mem = num(100.0 * dev["mem_used_mb"] / total) if isinstance(dev.get("mem_used_mb"), (int, float)) and total else None
    # The models loaded (2.9.12), as the column says: it counted the models answering a request at that moment (the
    # status's "occupants"), so an idle Tiiny with six models loaded read 0. The watchers' answer of the last two
    # minutes is taken where there is one; only if the list can't be had, the old count.
    try:
        models = len(running_ids(max_age=120))
    except Exception:  # noqa: BLE001
        occ = s.get("occupants") if isinstance(s.get("occupants"), list) else []
        models = sum(len(o.get("activate_model") or []) for o in occ if isinstance(o, dict))
    try:
        mem_learn(dev.get("mem_used_mb"), total)
    except Exception:  # noqa: BLE001  (learning must never cost a reading)
        pass
    return [t, num(hot), num(dev.get("util_percent")), mem, num((s.get("cpu") or {}).get("total_percent")),
            num((s.get("memory") or {}).get("usage_percent")), models, num(dev.get("power_w"))]


def span_words(secs):
    """A stretch of time in words: "45 s", "3 min", "2 h 5 min"."""
    s = int(max(0, secs))
    if s < 90:
        return f"{s} s"
    m = round(s / 60)
    return f"{m} min" if m < 60 else f"{m // 60} h" + (f" {m % 60} min" if m % 60 else "")


def telemetry_tick(status=None):
    """Called when a row is due (telemetry_round). Off without a Tiiny, or when the app's setup says "telemetry": false. A miss costs that
    minute's row and nothing more (2.9.12): it rested an hour after three misses, and a Tiiny that restarted or was
    locked for three minutes left an hour's gap in the graph. One short request a minute to a Tiiny that is off is
    nothing; the gap is said once in the log, and its end too."""
    cs = configs()
    app = next((a for a in sorted(cs, key=lambda a: (a != "normal", a)) if ((cs[a] or {}).get("tiiny") or {}).get("url")), None)
    if app is None:
        return
    CTX.app = app  # this thread works for whichever app was last checked: the Tiiny asked is the normal app's first
    try:
        versions_check()
    except Exception:  # noqa: BLE001  (the Tiiny off or locked: asked again in five minutes)
        pass
    if config().get("telemetry") is False:
        return
    now = time.time()
    try:
        row = telemetry_sample(status)
    except Exception as e:  # noqa: BLE001 (the Tiiny off, locked or busy: no row for this minute)
        # The real time since the first miss (2.10.2): rows come every 15 s while the NPU works, so three misses aren't 3 minutes.
        if not TELEMETRY["fails"]:
            TELEMETRY["since"] = now
        TELEMETRY["fails"] += 1
        if TELEMETRY["fails"] == 3:
            log(f"Telemetry: the Tiiny hasn't answered for {span_words(now - TELEMETRY['since'])} ({str(e)[:120]}); no readings until it does")
        return
    if TELEMETRY["fails"] >= 3:
        log(f"Telemetry: the Tiiny answers again after {span_words(now - TELEMETRY['since'])} without readings")
    TELEMETRY["fails"] = 0
    rows = telemetry_rows()
    with TELEMETRY_LOCK:
        rows.append(row)
        floor = now - TELEMETRY_KEEP_S
        try:
            if now - TELEMETRY["pruned"] > 6 * 3600:
                # Now and then the file is written afresh without what is older than 7 days.
                rows[:] = [r for r in rows if r[0] > floor]
                tmp = TELEMETRY_F + ".tmp"
                with open(os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w", encoding="utf-8") as f:
                    f.write("".join(json.dumps(r) + "\n" for r in rows))
                os.replace(tmp, TELEMETRY_F)
                TELEMETRY["pruned"] = now
            else:
                with open(os.open(TELEMETRY_F, os.O_WRONLY | os.O_CREAT | os.O_APPEND, 0o600), "a", encoding="utf-8") as f:
                    f.write(json.dumps(row) + "\n")
        except OSError as e:
            log(f"Telemetry: couldn't be written ({e})")


FAULTS_F = os.path.join(DATA, "npu_faults.jsonl")
FAULTS = {"rows": None}


def fault_rows():
    """The NPU faults of the last 7 days, oldest first: {"t", "code", "message", "models"} (models: null when unknown)."""
    with TELEMETRY_LOCK:
        if FAULTS["rows"] is None:
            rows, floor = [], time.time() - TELEMETRY_KEEP_S
            try:
                with open(FAULTS_F, encoding="utf-8") as f:
                    for line in f:
                        try:
                            r = json.loads(line)
                            if isinstance(r, dict) and isinstance(r.get("t"), (int, float)) and r["t"] > floor:
                                rows.append(r)
                        except ValueError:
                            pass
            except OSError:
                pass
            FAULTS["rows"] = rows
        return FAULTS["rows"]


def fault_keep(at, reason, models):
    """Keeps one NPU fault for the Telemetry graph (2.9.15): its time, the Tiiny's name and words for it, and the models
    loaded just before (short names). The same fault (same time) is kept once; older than 7 days is dropped."""
    rows = fault_rows()
    with TELEMETRY_LOCK:
        if any(abs(r["t"] - at) < 1 for r in rows):
            return
        row = {"t": round(float(at), 1), "code": str(reason.get("code") or "")[:80], "message": str(reason.get("message") or "")[:200],
               "models": None if models is None else sorted(str(m).split("/")[-1] for m in models)[:20]}
        rows.append(row)
        rows.sort(key=lambda r: r["t"])
        floor = time.time() - TELEMETRY_KEEP_S
        rows[:] = [r for r in rows if r["t"] > floor]
        try:
            tmp = FAULTS_F + ".tmp"
            with open(tmp, "w", encoding="utf-8") as f:
                for r in rows:
                    f.write(json.dumps(r) + "\n")
            os.replace(tmp, FAULTS_F)
        except OSError as e:
            log(f"Couldn't keep the NPU fault for the graph ({e}).")


def public_telemetry(hours):
    """The rows of the last [hours] (at most 7 days), thinned to at most about 720 so a week is as light as an hour:
    of each stretch the hottest and busiest reading is kept, so a short peak still shows."""
    hours = max(1, min(int(hours), TELEMETRY_KEEP_S // 3600))
    floor = time.time() - hours * 3600
    with TELEMETRY_LOCK:
        rows = [r for r in (TELEMETRY["rows"] or []) if r[0] > floor]
    # Thinned by time (2.9.21; by count before): the rows come every 15 s while the NPU is busy and once a minute
    # otherwise, and a busy hour mustn't take the place of a quiet day. Up to 720 rows are given as they are.
    span = hours * 3600 // 720
    if len(rows) <= 720:
        chunks, span = [[r] for r in rows], 0
    else:
        chunks = []
        for r in rows:
            k = int((r[0] - floor) // span)
            if chunks and chunks[-1][0] == k:
                chunks[-1][1].append(r)
            else:
                chunks.append((k, [r]))
        chunks = [c[1] for c in chunks]
    out = []
    for chunk in chunks:
        best = [chunk[-1][0]]
        for c in range(1, len(TELEMETRY_COLS)):
            vals = [r[c] for r in chunk if c < len(r) and r[c] is not None]
            best.append(max(vals) if vals else None)
        out.append(best)
    faults = [r for r in fault_rows() if r["t"] > floor]
    # The alarms that reach into the time shown (2.9.20); one still going on has "end": null.
    alarms = [dict(r) for r in alarm_rows() if r.get("end") is None or r["end"] > floor]
    # "fast_s" (2.9.21): the pace while the NPU is busy; "every_s" the pace otherwise, or of the thinned rows.
    return {"cols": list(TELEMETRY_COLS), "every_s": max(TEMP_EVERY_S, span), "fast_s": TEMP_BUSY_S, "hours": hours, "rows": out,
            "on": config().get("telemetry") is not False, "faults": faults, "alarms": alarms}
