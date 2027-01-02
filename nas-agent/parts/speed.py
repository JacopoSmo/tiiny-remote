"""Tiiny Remote NAS agent, part: The speed test, measured as the app does.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

# --- the speed test, measured as the app measures it (SpeedMeasure.kt) ---

def chat_timed(model, body, timeout=600, jid=""):
    """A chat answer (not streamed), with two tries more on a 500 (a just-loaded model, two requests at once)."""
    for retry in range(3):
        t0 = time.monotonic()
        code, o = call_json("POST", "/v1/chat/completions", body, timeout)
        secs = time.monotonic() - t0
        if code < 500 or retry == 2:
            break
        check_stop(jid, step_ok=False)
        time.sleep(10 * (retry + 1))
    if code >= 300:
        raise RuntimeError(f"{model.split('/')[-1]}: {error_text(o)}")
    return o, secs


def speed_one(jid, model, story):
    body = {"model": model, "stream": False, "max_tokens": 300, "temperature": 0.7,
            "messages": [{"role": "user", "content": story}]}
    thinking_off(body, model)
    o, secs = chat_timed(model, body, 600, jid)
    msg = ((o.get("choices") or [{}])[0]).get("message") or {}
    written = len((msg.get("content") or "") + (msg.get("reasoning_content") or ""))
    tokens = ((o.get("usage") or {}).get("completion_tokens") or 0) or max(1, written // 4)
    out = {"tokens": int(tokens), "secs": secs}
    # The model's own figures (llama.cpp's "timings", agent 2.5.6): writing speed alone, without the wait for the first
    # word. Not every model or TiinyOS sends them; said once per model in the log.
    t = o.get("timings") if isinstance(o.get("timings"), dict) else {}
    dec = t.get("predicted_per_second")
    if isinstance(dec, (int, float)) and dec > 0:
        out["decode"] = float(dec)
    if model not in TIMINGS_SEEN:
        TIMINGS_SEEN.add(model)
        log(f"Speed test: {model.split('/')[-1]} " + (f"reports its own timings (writes {dec:.1f} tok/s)" if "decode" in out else "sends no timings"))
    return out


TIMINGS_SEEN = set()


def chat_once(model, system_text, user, max_tokens, timeout=600, seed=None, temperature=None):
    """As the app's helper asks (Tools.chatOnce): thinking off, or low for a model that always thinks. [seed],
    [temperature] (2.9.38, the Translate test): fixed, so the same request gives the same answer next time."""
    mode = thinking_mode(model)
    body = {"model": model, "stream": False, "max_tokens": max_tokens + (1024 if mode == "always" else 0),
            "messages": [{"role": "system", "content": system_text}, {"role": "user", "content": user}]}
    if mode == "always":
        body["reasoning_effort"] = "low"
    else:
        body["chat_template_kwargs"] = {"enable_thinking": False}
    if isinstance(seed, int) and not isinstance(seed, bool):
        body["seed"] = seed
    if isinstance(temperature, (int, float)) and not isinstance(temperature, bool):
        body["temperature"] = temperature
    code, o = call_json("POST", "/v1/chat/completions", body, timeout)
    if code >= 300:
        raise RuntimeError(error_text(o))
    text = clean((((o.get("choices") or [{}])[0]).get("message") or {}).get("content") or "")
    text = re.sub(r"^```\w*\n?|\n?```$", "", text).strip().strip('"“”').strip()
    if not text:
        raise RuntimeError("The chat model sent an empty answer.")
    return text


def speed_job(jid, model, texts):
    def once():
        t0 = time.monotonic()
        out = chat_once(model, texts["job_system"], texts["job_text"], 700)
        if len(out) < 150:
            raise RuntimeError(f"{model.split('/')[-1]}: a summary of {len(out)} characters")
        # What the summary must keep (2.9.8, sent by the app): quick but without the facts isn't the job done.
        facts = [f for f in (texts.get("job_facts") or []) if isinstance(f, str)]
        if facts:
            kept = sum(1 for f in facts if re.search(f, out))
            if kept < int(texts.get("job_facts_min", 0) or 0):
                raise RuntimeError(f"{model.split('/')[-1]}: a summary that keeps only {kept} of {len(facts)} facts")
        return time.monotonic() - t0
    try:
        return once()
    except Lost:
        raise
    except RuntimeError:
        check_stop(jid, step_ok=False)
        time.sleep(5)
        return once()


def first_word(jid, model, system_text, question):
    """Seconds until the first piece of a streamed answer (thinking off where possible)."""
    body = {"model": model, "stream": True, "max_tokens": 24, "temperature": 0.0,
            "messages": [{"role": "system", "content": system_text}, {"role": "user", "content": question}]}
    thinking_off(body, model)
    t0 = time.monotonic()
    code, r = call("POST", "/v1/chat/completions", body, 600, stream=True)
    try:
        if code >= 300:
            raise RuntimeError(f"{model.split('/')[-1]}: HTTP {code}")
        for raw in r:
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
            failed = stream_error(o)  # an error frame in the stream (2.9.24), not a silent end
            if failed:
                raise RuntimeError(f"{model.split('/')[-1]}: the Tiiny ended the answer: {failed}")
            if d.get("content") or d.get("reasoning_content") or d.get("reasoning"):
                return time.monotonic() - t0
        raise RuntimeError(f"{model.split('/')[-1]}: no answer in the repeated-start check")
    except OSError as e:
        raise Lost(f"Lost the connection to the Tiiny ({e}).")
    finally:
        r.close()
        r.tr_conn.close()
        with LOCK:
            JOB_CONNS.discard(r.tr_conn)


def speed_prefix(jid, model, name, texts, say):
    system_text = f"Reference {uuid.uuid4()}\n\n" + texts["prefix_text"]
    say(f"the repeated-start check, {name} (reading {len(system_text) // 1000}k characters fresh)")
    cold = first_word(jid, model, system_text, texts["q1"])
    time.sleep(0.25)
    say(f"the repeated-start check, {name} (the same again)")
    same = first_word(jid, model, system_text, texts["q1"])
    time.sleep(0.25)
    say(f"the repeated-start check, {name} (a new question)")
    new_end = first_word(jid, model, system_text, texts["q2"])
    return {"model": name, "chars": len(system_text), "cold": cold, "same": same, "new_end": new_end}


def both(fn_a, fn_b):
    """Two requests at the same time; the first error is raised."""
    out, errs = [None, None], []

    app = getattr(CTX, "app", "normal")  # the job's app: its Tiiny (CTX is per thread)

    def go(i, fn):
        CTX.app = app
        try:
            out[i] = fn()
        except BaseException as e:  # noqa: BLE001 (raised again below)
            errs.append(e)
    ts = [threading.Thread(target=go, args=(0, fn_a)), threading.Thread(target=go, args=(1, fn_b))]
    for t in ts:
        t.start()
    for t in ts:
        t.join()
    if errs:
        raise errs[0]
    return out


def speed_pair(jid, big, small, n, texts, say):
    """[n] runs for a loaded pair; a run with an error is left out, not the pair (as on the phone)."""
    runs, checks, left, lost_in_row = [], [], 0, 0
    reloaded = set()

    def pause():
        check_stop(jid)
        time.sleep(0.25)
    i = 0
    while i < n:
        i += 1
        tag = f" (run {i} of {n})" if n > 1 else ""
        try:
            phone_first(jid, say)
            if i > 1:
                pause()
            say(f"{big['name']} alone{tag}")
            a = speed_one(jid, big["id"], texts["story"])
            pause()
            # The main model writing code (agent 2.5.4): speculative decoding guesses code far better than prose,
            # so the same model can write it much faster.
            ac = None
            if texts.get("code"):
                say(f"{big['name']} alone, writing code{tag}")
                ac = speed_one(jid, big["id"], texts["code"])
                pause()
            say(f"{small['name']} alone{tag}")
            b = speed_one(jid, small["id"], texts["story"])
            pause()
            say(f"both at the same time{tag}")
            a2, b2 = both(lambda: speed_one(jid, big["id"], texts["story"]), lambda: speed_one(jid, small["id"], texts["story"]))
            pause()
            say(f"{small['name']} twice at the same time{tag}")
            h1, h2 = both(lambda: speed_one(jid, small["id"], texts["story"]), lambda: speed_one(jid, small["id"], texts["story"]))
            pause()
            say(f"a helper job (condensing a chat), {small['name']}{tag}")
            sj = speed_job(jid, small["id"], texts)
            pause()
            say(f"the same job, {big['name']}{tag}")
            bj = speed_job(jid, big["id"], texts)
            runs.append({"big_alone": a, "small_alone": b, "big_both": a2, "small_both": b2, "help1": h1, "help2": h2,
                         "small_job": sj, "big_job": bj, **({"big_code": ac} if ac else {})})
            lost_in_row = 0
        except (Stopped, NightOver):
            raise
        except Exception as e:
            check_stop(jid, False)  # "Stop now" cuts the request: a stop, not a failure (2.9.12)
            if taken_away(jid, [big["id"], small["id"]], say):
                i -= 1  # the same run once more (2.9.42)
                continue
            left += 1
            log(f"Speed test: run {i} of {big['name']} + {small['name']} left out ({e})")
            # A model taken off the NPU meanwhile (unloaded in the app, 4 Dec: all 5 runs lost in 4 s): loaded again
            # before the next run, once per model and test.
            try:
                gone = [m for m in (big, small) if m["id"] not in running_ids()]
            except Exception:
                gone = []
            if gone and not reloaded:
                reloaded.add("pair")
                log(f"Speed test: {', '.join(m['name'] for m in gone)} taken off the NPU meanwhile; loading the pair again")
                try:
                    only_loaded(jid, [big["id"], small["id"]], say)
                except (Stopped, NightOver):
                    raise
                except Exception as e2:
                    log(f"Speed test: couldn't load the pair again ({e2})")
            if isinstance(e, Lost):
                lost_in_row += 1
                if lost_in_row >= 2 or not wait_back(jid, say):
                    raise
        if i == 1 or (not checks and runs):
            for m in (big, small):
                if any(c["model"] == m["name"] for c in checks):
                    continue
                try:
                    pause()
                    checks.append(speed_prefix(jid, m["id"], m["name"], texts, say))
                except (Stopped, NightOver):
                    raise
                except Exception as e:
                    check_stop(jid, False)  # "Stop now" cuts the request: a stop, not a failure (2.9.12)
                    log(f"Speed test: repeated-start check of {m['name']} left out ({e})")
    if not runs:
        raise RuntimeError("no run finished")
    return {"big_id": big["id"], "big_name": big["name"], "small_id": small["id"], "small_name": small["name"],
            "left": left, "runs": runs, "prefix": checks}


def run_speed(j, say):
    s = j["spec"]
    pairs = s.get("pairs") or []
    # Pairs measured in an earlier start of this job (the night ended, or it was queued again) aren't measured twice.
    prev = partial_of(j["id"])
    raws = [r for r in prev.get("raws") or [] if isinstance(r, dict) and r.get("runs")]
    lines = [x for x in prev.get("lines") or [] if isinstance(x, str) and x.endswith(": measured")]
    have = {(r.get("big_id"), r.get("small_id")) for r in raws}
    if have:
        log(f"Speed test: going on after {len(have)} of {len(pairs)} pairs measured before")
    for i, p in enumerate(pairs):
        check_stop(j["id"])
        big, small = p["big"], p["small"]
        name = f"{big['name']} + {small['name']}"
        if (big["id"], small["id"]) in have:
            continue

        def say_pair(msg, i=i):
            say(f"pair {i + 1} of {len(pairs)}, {msg}" if len(pairs) > 1 else msg)
        for attempt in (1, 2):
            try:
                began = time.time()
                only_loaded(j["id"], [big["id"], small["id"]], say_pair)
                raw = speed_pair(j["id"], big, small, int(s.get("runs", 1)), s["texts"], say_pair)
                if isinstance(raw, dict):
                    raw["took"] = round(time.time() - began, 1)  # loading included (2.9.31)
                raws.append(raw)
                lines.append(f"{name}: measured")
                partial_keep(j["id"], {"raws": list(raws), "lines": list(lines)})
                break
            except (Stopped, NightOver):
                raise
            except Exception as e:
                check_stop(j["id"], False)  # "Stop now" cuts the request: a stop, not a failure (2.9.12)
                log(f"Speed test, {name} failed: {e}")
                if isinstance(e, Lost) and attempt == 1 and wait_back(j["id"], say_pair):
                    continue
                lines.append(f"{name}: failed ({e})")
                break
    return {"raws": raws, "lines": lines}, f"{len(raws)} of {len(pairs)} pairs measured"
