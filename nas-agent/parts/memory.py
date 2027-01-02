"""Tiiny Remote NAS agent, part: The memory test and the reuse check.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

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
