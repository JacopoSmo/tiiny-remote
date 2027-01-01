"""Tiiny Remote NAS agent, part: The speed and quality tests, measured and asked as the app does.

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


# --- the quality test, asked as the app asks it (TestRunner.kt) ---

# Room for the grader per task. 16,000 let Qwen3.8 think 14 minutes over the German letter (and write nothing).
# Measured 29 Nov with one model's answers (Qwen3.8): 387 to 2,941 tokens per task. So 6,000 for one answer, 1,500
# more for each further answer side by side, at most 16,000; the log keeps measuring, to tune it with nine.
GRADE_ROOM = 6000


# The most room a grading gets, also what an empty grading at its cap is given once more (2.7.9); answers this long
# side by side (about 6,000 tokens of them) get the reasoning task's room too, whatever the task is called.
MAX_GRADE_ROOM = 32000
LONG_GRADE_CHARS = 24000


# Ten to twelve answers side by side (2.9.12: the pickers take twelve): the rule runs on at 1,500 tokens an answer, to
# 24,000 for twelve, twice that for a reasoning task or long answers. Up to nine answers nothing changes.
WIDE_GRADE_ROOM = 24000


def grade_room(answers, task=None, chars=0, context=0):
    """Room per grading; a reasoning task, or long answers (2.7.9), up to 32,000 (2.7.4): grading nine answers to the
    reasoning task thought until 16,000 and wrote nothing (6 Dec). [context], the grader's context window where the app
    knows it: the room never asks for more than the window has left after the prompt (about 3 characters a token)."""
    base = GRADE_ROOM + 1500 * max(0, answers - 1)
    if answers >= 10:
        wide = min(WIDE_GRADE_ROOM, GRADE_ROOM + 1500 * answers)
        room = 2 * wide if is_reasoning(task) or chars >= LONG_GRADE_CHARS else wide
    elif is_reasoning(task) or chars >= LONG_GRADE_CHARS:
        room = max(16000, min(MAX_GRADE_ROOM, 2 * base))
    else:
        room = min(16000, base)
    if context and context > 0:
        room = max(2000, min(room, context - chars // 3 - 500))
    return room


def is_reasoning(task):
    return isinstance(task, dict) and (task.get("id") == "reason" or "reason" in str(task.get("title", "")).lower())


# Room for a thinking model to think before it answers a task. 8,192 wasn't enough for the fresh, harder tasks
# (reasoning and code came back empty from Arete, Huihui, gpt-oss and Qwen3.8); more costs time only when used.
THINK_ROOM = 16384


def graded_by_words(names):
    """Who graded, for a job's finished line: [names] holds each graded task's own grader (the set's grader where a
    task names none). One name: that one. 2.9.44: with every task graded by the same model of its own, the line
    named the set's stand-in grader, which had graded nothing (25 Dec: "graded by Sage" for a set DaisyRose graded)."""
    who = list(dict.fromkeys(n for n in names if n))
    if not names:
        return "checked by the app"
    return "graded per task by the model best at it" if len(who) > 1 else f"graded by {who[0]}" if who else "graded"


def run_quality(j, say):
    """A quality test from a clean slate, as the speed test (2.7.5): only the model answering, or the one grading, is
    loaded; everything else (the helper, the decision, embedding, OCR, voice models…) is unloaded meanwhile. The models
    loaded before come back afterwards (run_job; a night shift's at its end)."""
    return quality_job(j, say)


def says(s):
    """What a quality job is called in the log (2.9.62): "Truth test" or (2.10.0) "Science test" when the app says so,
    else "Quality test". Only these three: the word comes with the job, and nothing else is taken from it into a log line."""
    said = s.get("says")
    return said if isinstance(said, str) and said in ("Truth test", "Science test") else "Quality test"


def quality_job(j, say):
    s = j["spec"]
    jid = j["id"]
    models, judge, tasks = s["models"], s["judge"], s["tasks"]
    # Asking again only what failed (agent 2.2.2): the answers and grades that came are given back and kept; only the
    # missing answers are asked, and only the tasks with a new answer (or no grade) are graded again.
    given = [a for a in s.get("given_answers") or [] if isinstance(a, dict) and a.get("text")]
    given_verdicts = {k: v for k, v in (s.get("given_verdicts") or {}).items() if v}
    given_verdicts2 = {k: v for k, v in (s.get("given_verdicts2") or {}).items() if v}
    given_judges2 = {k: v for k, v in (s.get("given_judges2") or {}).items() if isinstance(v, str)}
    # An earlier start of this very job (2.9.12: the night ended, a stop, queued again): its answers and grades count
    # as given too, so it goes on where it stopped. A grade made then stands unless one of its answers is asked now.
    prev = partial_of(jid).get("raw") or {}
    if prev:
        for a in prev.get("answers") or []:
            if isinstance(a, dict) and a.get("text") and not any(g["task"] == a.get("task") and g["model"] == a.get("model") for g in given):
                given.append(a)
        # The grades kept then are the whole truth, not an addition: a grade the app gave along that an answer asked
        # anew in that start made stale was dropped there, and must stay dropped here.
        given_verdicts = {k: v for k, v in (prev.get("verdicts") or {}).items() if v}
        given_verdicts2 = {k: v for k, v in (prev.get("verdicts2") or {}).items() if v}
        given_judges2 = {k: v for k, v in (prev.get("judges2") or {}).items() if isinstance(v, str)}
        log(f"{says(s)}: going on with {len(given)} answers and {len(given_verdicts)} grades from before")
    answers = list(given)
    asked = set()
    verdicts, verdicts2, judges2 = {}, dict(given_verdicts2), dict(given_judges2)

    def keep():
        """What the test has so far, kept as it comes: a stop, a failure or the night's end loses nothing."""
        got = dict(given_verdicts)
        # A grade of before stands only while none of its task's answers was asked anew.
        got = {k: v for k, v in got.items() if k not in asked}
        got.update({k: v for k, v in verdicts.items() if v})
        raw = {"judge": judge["name"], "answers": list(answers), "order": s["order"], "verdicts": got, "set": s.get("set", "reference")}
        v2 = {k: v for k, v in verdicts2.items() if v and (k not in asked or k in fresh2)}
        if v2:
            raw["verdicts2"] = v2
            raw["judges2"] = {k: judges2[k] for k in v2 if k in judges2}
        partial_keep(jid, {"raw": raw})
    fresh2 = set()  # second grades made in this start
    for i, m in enumerate(models):
        todo = [t for t in tasks if not any(a["task"] == t["id"] and a["model"] == m["name"] for a in given)]
        # A task with an image (2.9.40) is asked only of a model that sees images: the others get the app's mark instead
        # of an answer (no grade for it, not missing, not asked again). Not "asked": no grade of before goes stale by it.
        blind = [t for t in todo if t.get("image") and not m.get("sees_images")]
        for t in blind:
            answers.append({"task": t["id"], "model": m["name"], "secs": 0.0,
                            "text": str(t.get("not_asked") or "(not asked: this model doesn't see images)")})
        if blind:
            log(f"{says(s)}: {m['name']} doesn't see images: {', '.join(repr(t.get('title', t['id'])) for t in blind)} not asked")
            todo = [t for t in todo if t not in blind]
            keep()
        if not todo:
            continue
        check_stop(jid)
        # A model that won't load costs its own answers, not everybody's (2.9.12; the app's own test since 5.8.28):
        # the whole job failed here, and every answer of the models before went with it.
        try:
            only_loaded(jid, [m["id"]], say)
        except (Stopped, NightOver):
            raise
        except Exception as e:
            check_stop(jid, False)  # "Stop now" cuts the request: a stop, not a failure (2.9.12)
            log(f"{says(s)}: {m['name']} couldn't be loaded ({e}): its tasks stay unanswered")
            for t in todo:
                asked.add(t["id"])
                answers.append({"task": t["id"], "model": m["name"], "text": "", "secs": 0.0})
            keep()
            continue
        thinks = thinking_mode(m["id"]) != "none"
        # A Gaps job for tasks answered without thinking starts with twice the room (2.7.9).
        try:
            room = min(4 * THINK_ROOM, max(THINK_ROOM, int(s.get("think_room") or THINK_ROOM)))
        except (TypeError, ValueError, OverflowError):
            room = THINK_ROOM
        # Answers lost to an NPU fault aren't the model's (2.9.15; 13 Dec: two empty answers within seconds, then the
        # Tiiny reported its fault, and both stood as "no answer"). What failed in the minute before a fault is taken
        # back and asked once more when the NPU is up again; a second fault with the same model leaves its open tasks
        # marked "npu_fault" instead.
        queue = [t for t in tasks if t in todo]
        failed_at, faults, since = {}, 0, time.time()

        def lost_to_fault():
            """After a failed answer: was it an NPU fault? Then its losses go back into the queue (once). False: stop
            asking this model (its open tasks are marked)."""
            nonlocal faults, since
            f = npu_fault(since)
            if not f:
                return True
            at = f["at"] / 1000.0
            since = max(time.time(), at) + 1
            faults += 1
            lost = [x for x in answers if x["model"] == m["name"] and not x["text"] and failed_at.get(x["task"], 0) >= at - 60]
            again = [t for t in tasks if any(x["task"] == t["id"] for x in lost)]
            for x in lost:
                answers.remove(x)
            if faults == 1:
                log(f"{says(s)}: the Tiiny's NPU reported a fault ({f.get('code') or 'no name'}) while {m['name']} answered: "
                    f"{len(again)} answer(s) lost to it aren't counted and are asked once more")
                try:
                    only_loaded(jid, [m["id"]], say)
                    queue.extend(t for t in again if t not in queue[pos[0]:])
                    return True
                except (Stopped, NightOver):
                    raise
                except Exception as e:
                    check_stop(jid, False)
                    log(f"{says(s)}: {m['name']} couldn't be loaded again after the fault ({e})")
            else:
                log(f"{says(s)}: a second NPU fault with {m['name']}: its open tasks stay open, marked as an NPU fault")
            for t in again + [t for t in queue[pos[0]:] if t not in again]:
                answers.append({"task": t["id"], "model": m["name"], "text": "", "secs": 0.0, "npu_fault": True})
            del queue[pos[0]:]
            keep()
            return False
        pos = [0]
        checked_end = False
        while True:
            while pos[0] < len(queue):
                t = queue[pos[0]]
                pos[0] += 1
                k = tasks.index(t)
                asked.add(t["id"])
                check_stop(jid)
                phone_first(jid, say)
                say(f"{m['name']} ({i + 1} of {len(models)}), task {k + 1} of {len(tasks)}: {t['title']}")
                base = int(t.get("max_tokens", 1500))
                # A fixed seed (2.9.8, sent by the app): the same model gives the same answer next month. Qwen models at
                # their model card's values (0.3 while thinking is near what Qwen warns makes them repeat), as the app.
                qwen = "qwen" in m["id"].lower()
                body = {"model": m["id"], "temperature": (0.6 if thinks else 0.7) if qwen else 0.3, "max_tokens": base + (room if thinks else 0),
                        "messages": [{"role": "system", "content": s["answer_system"]}, {"role": "user", "content": t["prompt"]}]}
                if isinstance(t.get("image"), str) and t["image"].startswith("data:image/"):
                    # With its image, as the app sends one in a chat: the image first, then the text.
                    body["messages"][1]["content"] = [{"type": "image_url", "image_url": {"url": t["image"]}},
                                                      {"type": "text", "text": t["prompt"]}]
                if qwen:
                    body["top_p"] = 0.95 if thinks else 0.8
                if isinstance(s.get("seed"), int):
                    body["seed"] = s["seed"]
                try:
                    # Streamed: a long think outlasts the Tiiny's 10-minute wait for a silent request.
                    info = {}
                    text, secs = chat_streamed_retry(jid, m["id"], body, lambda _m: None, info=info)
                    no_think = double = False
                    info3 = None
                    # Ran out of room (no answer, or one cut off at the cap; 2.7.9): twice the room first, then without
                    # thinking (2.5.8), each marked, as the app does.
                    # 2.9.61: a job may ask for one try ("one_try", the app's Truth test): no second try with twice the
                    # room, straight to the one without thinking. On 31 Dec 2026 three such second tries took 74 minutes
                    # and gave no answer, and the two that did answer answered wrong.
                    if thinks and (not text or info.get("finish") == "length") and room < 2 * THINK_ROOM and not s.get("one_try"):
                        log(f"{says(s)}: {m['name']}, {t['title']}: the thinking used up its room; asked again with twice the room")
                        info = {}
                        text2, secs2 = chat_streamed_retry(jid, m["id"], dict(body, max_tokens=base + 2 * THINK_ROOM), lambda _m: None, info=info)
                        secs += secs2
                        text, double = text2, True
                    if thinks and (not text or info.get("finish") == "length"):
                        check_stop(jid)
                        log(f"{says(s)}: {m['name']}, {t['title']}: the thinking used up all its room; asked again without thinking")
                        again = dict(body, max_tokens=base)
                        thinking_off(again, m["id"])
                        info3 = {}
                        text, secs2 = chat_streamed_retry(jid, m["id"], again, lambda _m: None, info=info3)
                        secs += secs2
                        no_think, double = True, False
                    if not text:
                        raise RuntimeError("an empty answer" + (", also without thinking" if no_think else ""))
                    # Stopped at the task's own length limit, with no more room to give (2.9.18): a model that doesn't
                    # think, or one asked again without thinking. Graded as it is, and marked, so a low grade for half
                    # an answer can be told from a poor one. (Answer now ends an answer too; that isn't this.)
                    cut = (info3 if no_think else info).get("finish") == "length" and (no_think or not thinks)
                    if cut:
                        log(f"{says(s)}: {m['name']}, {t['title']}: the answer was cut off at the task's room ({base} tokens); graded as it is")
                    answers.append({"task": t["id"], "model": m["name"], "text": text, "secs": secs,
                                    **({"no_think": True} if no_think else {}), **({"double_room": True} if double else {}),
                                    **({"cut": True} if cut else {})})
                except (Stopped, NightOver):
                    raise
                except Exception as e:
                    check_stop(jid, False)  # "Stop now" cuts the request: a stop, not a failure (2.9.12)
                    if taken_away(jid, [m["id"]], say):
                        pos[0] -= 1  # the same task once more (2.9.42)
                        continue
                    log(f"{says(s)}: {m['name']}, {t['title']}: no answer ({e})")
                    answers.append({"task": t["id"], "model": m["name"], "text": "", "secs": 0.0})
                    failed_at[t["id"]] = time.time()
                    if not lost_to_fault():
                        break
                keep()
            # The Tiiny reports a fault only once its NPU is up again: answers that failed in the last minute get one
            # look half a minute later, before the next model is loaded.
            if checked_end or not any(time.time() - v < 90 for v in failed_at.values()):
                break
            checked_end = True
            for _ in range(6):
                check_stop(jid)
                time.sleep(5)
            before = len(queue)
            if not lost_to_fault() or len(queue) == before:
                break
        # Done with this model: out of the way, so the next one (and the grader) loads into free room.
        if m["id"] != judge["id"]:
            try:
                call("POST", f"/api/v1/models/{urllib.parse.quote(m['id'], safe='')}/stop", timeout=120)
            except Exception:
                pass
    check_stop(jid)
    # Tasks with one right answer ("check") are graded by the app's code when the result arrives: no grader here.
    regrade = [t for t in tasks if not t.get("check") and (t["id"] in asked or t["id"] not in given_verdicts)]
    for t in tasks:
        if t not in regrade and t["id"] in given_verdicts:
            verdicts[t["id"]] = given_verdicts[t["id"]]
    # Each task by its own grader where the app names one (agent 2.6.7: the model best at it, which wrote it), else
    # the set's grader; grouped so each grader loads once.
    def grader_of(t):
        g = t.get("judge")
        return g if isinstance(g, dict) and g.get("id") else judge
    default2 = s.get("judge2") if isinstance(s.get("judge2"), dict) and s["judge2"].get("id") else None

    def second_of(t):
        g = t.get("judge2")
        g = g if isinstance(g, dict) and g.get("id") else default2
        return g if g and g["id"] != grader_of(t)["id"] else None
    keep()
    for gid in dict.fromkeys(grader_of(t)["id"] for t in regrade):
        g = next(grader_of(t) for t in regrade if grader_of(t)["id"] == gid)
        # A grader that won't load leaves its tasks ungraded (the app asks for them again), the answers kept (2.9.12).
        try:
            only_loaded(jid, [gid], say)
        except (Stopped, NightOver):
            raise
        except Exception as e:
            check_stop(jid, False)  # "Stop now" cuts the request: a stop, not a failure (2.9.12)
            log(f"{says(s)}: the grader {g['name']} couldn't be loaded ({e}): its tasks stay ungraded")
            continue
        for k, t in enumerate(tasks):
            if t in regrade and grader_of(t)["id"] == gid:
                verdicts[t["id"]] = grade_task(jid, g, s, t, answers, k, len(tasks), say)
                keep()
    # A grader among the tested models (agent 2.5.9): its own answers are graded by the second grader as well, in
    # the same side-by-side way; the app takes the grader's own grade from that, the others' from the first.
    # Its answers may be among the given ones only: grading the grader's own answers afterwards, nothing asked again.
    tested = {m["name"] for m in models} | {a["model"] for a in given}
    again2 = [t for t in tasks if not t.get("check") and grader_of(t)["name"] in tested and second_of(t)
              and second_of(t)["id"] != grader_of(t)["id"] and (t["id"] in asked or t["id"] not in verdicts2)]
    for k in [k for k in judges2 if k not in verdicts2]:
        judges2.pop(k)
    for gid in dict.fromkeys(second_of(t)["id"] for t in again2):
        g2 = next(second_of(t) for t in again2 if second_of(t)["id"] == gid)
        try:
            only_loaded(jid, [gid], say)
        except (Stopped, NightOver):
            raise
        except Exception as e:
            check_stop(jid, False)  # "Stop now" cuts the request: a stop, not a failure (2.9.12)
            log(f"{says(s)}: the second grader {g2['name']} couldn't be loaded ({e})")
            continue
        for k, t in enumerate(tasks):
            if t in again2 and second_of(t)["id"] == gid:
                verdicts2[t["id"]] = grade_task(jid, g2, s, t, answers, k, len(tasks), say, own=grader_of(t)["name"])
                judges2[t["id"]] = g2["name"]
                fresh2.add(t["id"])
                keep()
    for t in tasks:
        if not t.get("check") and grader_of(t)["name"] in tested and not second_of(t):
            log(f"{says(s)}: {grader_of(t)['name']} graded its own answer to {t['title']} (no second grader known)")
    # The set's second grader named only when it graded something of the set's grader.
    judge2 = default2 if default2 and any(judges2.get(k) == default2["name"] or (k in verdicts2 and k not in judges2)
                                          for k in verdicts2) else None
    raw = {"judge": judge["name"], "answers": answers, "order": s["order"], "verdicts": verdicts, "set": s.get("set", "reference")}
    raw["grade_took"] = {g: [round(v[0], 1), v[1]] for g, v in GRADE_TOOK.pop(jid, {}).items() if v[1] > 0}
    per_task = {t["id"]: t["judge"]["name"] for t in tasks if isinstance(t.get("judge"), dict) and t["judge"].get("name")}
    # A kept grade keeps who gave it (the app sends them back when it asks again).
    for k, v in (s.get("given_judges") or {}).items():
        if isinstance(v, str) and k in verdicts and not any(t["id"] == k for t in regrade):
            per_task[k] = v
    if per_task:
        raw["judges"] = {k: v for k, v in per_task.items() if k in verdicts}
        raw["judges2"] = {k: v for k, v in judges2.items() if k in per_task}
    if judge2 or verdicts2:
        raw.update({"judge2": judge2["name"] if judge2 else "", "verdicts2": verdicts2})
    graded = [t for t in tasks if not t.get("check")]
    by = graded_by_words([per_task.get(t["id"], judge["name"]) for t in graded])
    if graded and judge2:
        by += f" (its own answers by {judge2['name']})"
    if graded and len(graded) < len(tasks):
        by += f" ({len(tasks) - len(graded)} checked by the app)"
    if not models:
        return {"raw": raw}, (f"{judge['name']}'s own answers graded by {judge2['name']}" if judge2 else "nothing to ask or grade")
    # Only the models that gave an answer are counted as having answered (2.9.13: one that couldn't load was counted).
    did = len({a["model"] for a in answers if a.get("text")} & {m["name"] for m in models})
    return {"raw": raw}, f"{did} models answered {len(tasks)} tasks, {by}" + (f"; {len(models) - did} of the {len(models)} asked gave no answer" if did < len(models) else "")


GRADE_TOOK = {}  # job -> grader's name -> [seconds spent grading, answers graded]


def grade_task(jid, judge, s, t, answers, k, n, say, own=None):
    """One task graded by [judge]: all its answers side by side as A, B, C… in the app's order; streamed, with room
    to think; an empty reply graded again without thinking. [own]: whose answers it grades for (the first grader's)."""
    check_stop(jid)
    phone_first(jid, say)
    say(f"{judge['name']} grades task {k + 1} of {n}: {t['title']}" + (f" ({own}'s own answers)" if own else ""))
    shown = s["order"][t["id"]]
    prompt = grade_prompt(s["grade"], t, [(chr(65 + i), next((a["text"] for a in answers if a["task"] == t["id"] and a["model"] == name), ""))
                                         for i, name in enumerate(shown)])
    # Room to think over nine long answers, and streamed (the Tiiny cuts a silent request after 10 minutes):
    # with less, long tasks (summary, code, the letter) came back without a grade.
    most = max(MAX_GRADE_ROOM, 2 * WIDE_GRADE_ROOM if len(shown) >= 10 else 0)
    window = judge.get("context") if isinstance(judge.get("context"), int) else 0
    full = grade_room(len(shown), t, len(prompt))
    room = grade_room(len(shown), t, len(prompt), window)
    if room < full:
        log(f"{says(s)}: grading {t['title']}: {room} tokens of room instead of {full}, what {judge['name']}'s context window of {window} leaves")
    if window:
        most = max(2000, min(most, window - len(prompt) // 3 - 500))
    body = {"model": judge["id"], "temperature": 0.0, "max_tokens": room, "messages": [{"role": "user", "content": prompt}]}
    if isinstance(s.get("seed"), int):
        body["seed"] = s["seed"]  # the fixed seed for the grader too (2.9.9): the same answers get the same grades
    if "qwen" in judge["id"].lower():
        # Thinking at temperature 0 is what Qwen warns makes it repeat (grading that wrote nothing after 14 min).
        del body["temperature"]
        qwen_sampling(body, judge["id"], True)
    try:
        info = {}
        verdict, secs = chat_streamed_retry(jid, judge["id"], body, lambda _m: None, info=info)
        # What grading took, per grader (2.9.31): the app's estimates rest on it.
        took = GRADE_TOOK.setdefault(jid, {}).setdefault(judge["name"], [0.0, 0])
        took[0] += secs
        took[1] += len(shown)
        # Measured, to set GRADE_ROOM from what grading really takes: time, thinking, and whether it hit the cap.
        log(f"{says(s)}: grading {t['title']}: {int(secs) // 60} min {int(secs) % 60} s, "
            f"{info.get('thought', 0) // 1000}k characters"
            + (f", {info['tokens']} tokens" if info.get("tokens") else "")
            + (f", stopped at the cap ({room} tokens)" if info.get("finish") == "length" else "")
            + ("" if verdict else ", nothing written"))
        if not verdict and info.get("finish") == "length" and room < most:
            # Thought to the cap and wrote nothing: once more with the most room (2.7.9), before grading without thinking.
            log(f"{says(s)}: grading {t['title']}: the thinking used up its room; again with {most // 1000}k")
            # Not just the same thinking for longer (2.9.9): a penalty against repeating, the way out of a loop.
            verdict, _ = chat_streamed_retry(jid, judge["id"], dict(body, max_tokens=most, presence_penalty=0.5), lambda _m: None)
        if not verdict:
            check_stop(jid)
            # Thought it over and then wrote nothing (the German letter, every time with Qwen3.8): graded again
            # without thinking, which writes the grades straight away.
            log(f"{says(s)}: grading {t['title']}: empty reply; graded again without thinking")
            thinking_off(body, judge["id"])
            if "qwen" in judge["id"].lower():
                # Qwen's own values for a round without thinking (2.9.44; the thinking ones stayed).
                body.pop("temperature", None)
                body.pop("top_p", None)
                qwen_sampling(body, judge["id"], False)
            verdict, _ = chat_streamed_retry(jid, judge["id"], body, lambda _m: None)
            if not verdict:
                log(f"{says(s)}: grading {t['title']}: empty again, left ungraded")
        return verdict
    except (Stopped, NightOver):
        raise
    except Exception as e:
        check_stop(jid, False)  # "Stop now" cuts the request: a stop, not a failure (2.9.12)
        if taken_away(jid, [judge["id"]], say):
            return grade_task(jid, judge, s, t, answers, k, n, say, own)  # once more (2.9.42)
        log(f"{says(s)}: grading {t['title']} failed ({e})")
        return ""


GRADE_CUT = "\n[The answer goes on: only its first 6,000 characters are shown here. Don't mark it down for stopping.]"


def grade_prompt(g, task, answers):
    """The grader's prompt, built exactly as QualityMath.gradePrompt builds it (the app sends the fixed parts)."""
    out = g["intro"] + "TASK:\n" + task["prompt"] + "\n\n" + "WHAT A GOOD ANSWER DOES:\n" + task["rubric"] + "\n\n"
    for label, text in answers:
        shown = (text or "").strip() and text or "(no answer)"
        # A long answer is shown to 6,000 characters, and the grader is told so (2.9.12; the app the same from 5.8.31):
        # an answer that seemed to stop mid-sentence was graded as unfinished.
        out += f"=== ANSWER {label} ===\n" + shown[:6000] + (GRADE_CUT if len(shown) > 6000 else "") + "\n\n"
    return out + g["outro"]
