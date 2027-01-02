"""Tiiny Remote NAS agent, part: The temperature test, asked as the app asks it.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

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
    """The conversations for one loaded model: the four requests each, as far as they go (as TempTest.measure).
    [tasks] (2.9.40, sent by app 5.8.101): each with its own question and right answer, the longer task among them;
    without them the two conversations of before."""
    question, right = str(s.get("question", "")), str(s.get("right", ""))
    names = [str(x) for x in (s.get("phases") or ["Short question", "Long conversation"])][:2]
    asks = [(n, long, question, right) for n, long in zip(names, [False, True])]
    sent = [t for t in (s.get("tasks") or []) if isinstance(t, dict) and isinstance(t.get("question"), str) and t["question"]]
    if sent:
        asks = [(str(t.get("name", "")), bool(t.get("long")), t["question"], str(t.get("right", ""))) for t in sent][:6]
    think, answer = float(m.get("think", 0.93)), float(m.get("answer", 0.7))
    phases = []
    for name, long, question, right in asks:
        q = (str(s.get("filler", "")) + "\n\n" if long else "") + question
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
            while True:
                began = time.time()
                only_loaded(j["id"], [m["id"]], say_m)
                r["phases"] = temp_model(j["id"], m, s, say_m)
                # Its model unloaded from outside meanwhile (2.9.42): this model from its start again.
                if not (any(isinstance(x, dict) and x.get("why") for ph in r["phases"] for x in ph.values())
                        and taken_away(j["id"], [m["id"]], say_m, reload=False)):
                    break
            r["took"] = round(time.time() - began, 1)  # loading included (2.9.31): what the app's estimates rest on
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
