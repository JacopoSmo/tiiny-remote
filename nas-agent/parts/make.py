"""Tiiny Remote NAS agent, part: Things to make: images, video, speech, music, chat answers.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

# --- things to make ---

UNLOAD_PATIENCE_S = 60


def wait_unloaded(models):
    """Until [models] have left the Tiiny's running list, at most a minute: until then it still counts them."""
    until = time.time() + UNLOAD_PATIENCE_S
    while time.time() < until:
        try:
            if not set(models) & running_ids():
                return
        except Exception:
            pass  # a blip: asked again in 2 s, at most until the minute is up
        time.sleep(2)


def make_room(jid, model, say):
    """[model] loaded, unloading only what must go for it: how much the Tiiny says (unload_candidate), which as the app
    chooses (room_order, 2.9.19: the helper first, the decision model after it, the other small ones the largest first,
    the main chat model last; the Tiiny's own pick if that can't say). Tests instead use only_loaded (a clean slate)."""
    if model in running_ids():
        # One that is still loading (started by the phone, say) is waited for (2.10.2): it was taken for loaded, and the
        # job's first request met "not loaded".
        if model not in ready_ids():
            say(f"waiting for {model.split('/')[-1]} to finish loading")
            wait_loaded(jid, model)
        return
    for _ in range(4):  # as the app does: ask again after each round, in case one unload wasn't enough
        try:
            code, o = call_json("GET", f"/api/v1/models/{urllib.parse.quote(model, safe='')}/unload_candidate", timeout=30)
        except Exception:
            code, o = 0, {}
        if code != 200 or not isinstance(o, dict):
            return only_loaded(jid, [model], say)  # a Tiiny that can't say: everything else goes, as before
        victims = [str(m) for m in (o.get("model_id") or []) if m] or \
            [str((o.get("candidate") or {}).get("model_id") or "")]
        victims = [m for m in victims if m and m != model]
        # Filled to exactly 100% the load hangs (Arete 56% into 56% free, 2 Dec): it needs NPU_MARGIN to spare, so
        # the smallest other model that gives it goes too (agent 2.5.15).
        try:
            spare = float(o.get("npu_available")) - float(o.get("npu_required"))
        except (TypeError, ValueError):
            spare = NPU_MARGIN
        # What goes, in the app's one order (2.9.19; before: the smallest that frees enough, the helper and d3 last).
        # The Tiiny's own pick is the fallback (it names one at a time, often too small).
        if o.get("unload_required") or spare < NPU_MARGIN:
            try:
                others = shares_other(model)
                picked = room_order(others, -spare + NPU_MARGIN, *roles(others))
            except Exception:
                picked = []
            if picked:
                for m in picked:
                    say(f"unloading {m.split('/')[-1]} (for room)")
                    call("POST", f"/api/v1/models/{urllib.parse.quote(m, safe='')}/stop", timeout=120)
                # Asked again only once they're gone: a Tiiny that still counts them would make it pick more.
                wait_unloaded(picked)
                continue
        if not o.get("unload_required") and spare < NPU_MARGIN:
            small = smallest_other(model, NPU_MARGIN - spare)
            if not small:
                break
            say(f"unloading {small.split('/')[-1]} (the NPU would be full to the last percent)")
            call("POST", f"/api/v1/models/{urllib.parse.quote(small, safe='')}/stop", timeout=120)
            continue
        if not o.get("unload_required") or not victims:
            break
        for m in victims:
            say(f"unloading {m.split('/')[-1]} (for room)")
            call("POST", f"/api/v1/models/{urllib.parse.quote(m, safe='')}/stop", timeout=120)
    # Fits learnt (2.9.28): where this model's start was dropped before with this much NPU memory free or more, one
    # model goes first, by the one room order, instead of a try that is known to fail.
    free, had, early = npu_free_gb(), fits_get(model), None
    if fits_room_first(had, free):
        early = first_to_go(model)
        if early:
            log(f"{model.split('/')[-1]}: its start was dropped before with {had:.1f} GB of NPU memory free; now {free:.1f} GB are free, "
                f"so {early.split('/')[-1]} (first in the room order) is unloaded before the load.")
            say(f"unloading {early.split('/')[-1]} (its start failed before with this little free)")
            call("POST", f"/api/v1/models/{urllib.parse.quote(early, safe='')}/stop", timeout=120)
            wait_unloaded([early])  # 2.10.2: loaded only once the room is there
    say(f"loading {model.split('/')[-1]}")
    began = time.time()
    code, o = call_json("POST", f"/api/v1/models/{urllib.parse.quote(model, safe='')}/launch", {"model_id": model}, timeout=120)
    if code >= 300:
        raise RuntimeError(f"{model.split('/')[-1]}: {error_text(o)}")
    try:
        wait_loaded(jid, model, limit=LOAD_PATIENCE_S)
        load_took(model, time.time() - began)  # a making job's load counts too (2.9.33)
        if not early and fits_after_load(had, free) != had:
            fits_set(model, None)  # it started with that little free: the entry no longer holds
    except LoadHung as hung:
        if hung.dropped and free is not None and not early:
            fits_set(model, fits_after_fail(had, free))
        # Only a load that truly hung or was dropped (2.9.12): a network blip while asking is waited out in
        # wait_loaded and costs no model. What goes: the first in the one room order (2.9.25; the biggest other before).
        big = first_to_go(model)
        if not big:
            raise
        name = model.split('/')[-1]
        # What happened, as it was (2.10.2): a dropped load was said to have run out the whole time.
        what = "was dropped by the Tiiny while loading" if hung.dropped else f"didn't finish loading in {LOAD_PATIENCE_S // 60} min"
        log(f"{name} {what} beside the others: unloading {big.split('/')[-1]} (first in the room order among the models of 10% or more) and trying again.")
        say(f"unloading {big.split('/')[-1]} (the load hung)")
        call("POST", f"/api/v1/models/{urllib.parse.quote(model, safe='')}/stop", timeout=120)
        call("POST", f"/api/v1/models/{urllib.parse.quote(big, safe='')}/stop", timeout=120)
        wait_unloaded([model, big])
        say(f"loading {name} again")
        code, o = call_json("POST", f"/api/v1/models/{urllib.parse.quote(model, safe='')}/launch", {"model_id": model}, timeout=120)
        if code >= 300:
            raise RuntimeError(f"{name}: {error_text(o)}")
        wait_loaded(jid, model)


def save_file(jid, name, data):
    with open(os.path.join(job_dir(jid), name), "wb") as f:
        f.write(data)
    return name


def audio_ext(b):
    return "wav" if b[:4] == b"RIFF" else "mp3"


def run_image(j, say):
    s, jid = j["spec"], j["id"]
    make_room(jid, s["model"], say)
    try:
        return make_images(jid, s, say)
    except (Stopped, Lost):
        # ■ Stop now (2.9.29): the Tiiny goes on making an image whose request was closed, and only unloading its model
        # ends it (Tiiny support, 21 Dec: "interrupt all" ends chat answers only).
        if JOB_STOP.get(jid) in ("now", "delete"):
            end_image_on_tiiny(s["model"], say)
            raise Stopped()
        raise


def end_image_on_tiiny(model, say):
    """Unloads [model] so the image it is making ends on the Tiiny; the next job loads what it needs."""
    try:
        code, _ = call("POST", f"/api/v1/models/{urllib.parse.quote(model, safe='')}/stop", timeout=120)
        say(f"unloaded {model.split('/')[-1]}: an image only ends on the Tiiny that way (HTTP {code})")
    except Exception as e:  # noqa: BLE001 - the job is stopped either way
        log(f"Unloading {model.split('/')[-1]} to end its image failed: {e}")


IMAGE_STREAM_MISSING = set()  # Tiiny addresses without the streamed image route (404/405): the plain route only


def make_images(jid, s, say):
    body = dict(s["body"])
    count, seed = max(1, min(4, int(s.get("count", 1)))), s.get("seed")
    files = []
    for i in range(count):
        check_stop(jid)
        if seed is not None:
            body["seed"] = int(seed) + i
        why = None  # the streamed route's reason for a failure, said if the plain route fails too
        for attempt in range(7):
            say("making the image" if count == 1 else f"making image {i + 1} of {count}")
            # The streamed route first (2.9.29): only it names why an image failed ("Request failed" alone on the plain
            # route, Tiiny support 21 Dec). Whatever goes wrong with it, the plain route still makes the image.
            if attempt == 0:
                b64, why = image_streamed(jid, body)
            else:
                b64 = None
            route = "streamed" if b64 else "plain"
            if b64 is None:
                code, o = call_named("POST", "/v1/images/generations", body, 3600)
                data = o.get("data") if isinstance(o, dict) else None
                if code < 300 and data:
                    b64 = data[0].get("b64_json") or ""
                    if not b64:
                        raise RuntimeError("The Tiiny sent no image back.")
                else:
                    err = error_text(o)
                    if "backend fail" not in err or attempt == 6:
                        if files:
                            # Said (2.9.44): one of several that failed after others were made was dropped without a word.
                            log(f"Image {i + 1} of {count} wasn't made ({image_fail_said(why if why and why != 'unknown' else err)[:200]}); the {len(files)} made before are kept")
                            break
                        # The streamed route's reason where it gave one: the plain route says only "Request failed".
                        raise RuntimeError(image_fail_said(why if why and why != "unknown" else err))
                    time.sleep(10)
                    continue
            files.append(save_file(jid, "image.png" if count == 1 else f"image_{i + 1}.png", base64.b64decode(b64)))
            # Which route made it (2.9.30): the log of 21 Dec couldn't tell.
            log(f"Image {i + 1} of {count} came by the {route} route" + (f" (the streamed one said: {why[:120]})" if why and route == "plain" else ""))
            break
    return {"files": files}, f"{len(files)} image{'s' if len(files) != 1 else ''}"


def image_stream_body(body):
    """The plain route's body for /v1/image/generate/stream: width and height instead of size, no previews asked."""
    try:
        w, h = (int(x) for x in str(body.get("size", "")).lower().split("x"))
    except ValueError:
        return None
    b = {k: v for k, v in body.items() if k not in ("size", "n", "response_format")}
    b.update(width=w, height=h, stream_return_steps=[])
    return b


def image_streamed(jid, body):
    """One image by the streamed route: (its base64, None), or (None, the reason it gave or None) for the plain
    route. Nothing is raised for a failure here: how the Tiiny takes this request isn't tested, so the plain route,
    which made every image until 2.9.28, is always asked before a job fails. That holds for a connection that breaks
    off too (2.9.44: a break while sending or reading ended the job before the plain route was asked); only a Stop
    goes through."""
    target = (config().get("tiiny") or {}).get("url", "")
    b = image_stream_body(body)
    if b is None or target in IMAGE_STREAM_MISSING:
        return None, None
    try:
        code, r = call("POST", "/v1/image/generate/stream", dict(b, app_id=APP_ID), 3600, stream=True)
    except (OSError, httpclient.HTTPException, Lost) as e:
        log(f"Streamed image route: the request broke off ({str(e)[:160]}); the plain route is asked")
        return None, None
    image, failed, event = None, None, "message"
    try:
        if code in (404, 405):
            IMAGE_STREAM_MISSING.add(target)
            log("The Tiiny has no streamed image route: images go by the plain route")
            return None, None
        if code >= 300:
            log(f"Streamed image route: HTTP {code}: {r.read(300).decode('utf-8', 'replace')}; the plain route is asked")
            return None, None
        for raw in r:
            check_stop(jid, step_ok=False)
            line = raw.decode("utf-8", "replace").strip()
            if line.startswith("event:"):
                event = line[6:].strip()
                continue
            if not line.startswith("data:"):
                continue
            try:
                o = json.loads(line[5:].strip())
            except ValueError:
                continue
            kind = event if event != "message" else (o.get("event") or o.get("type") or o.get("status") or "")
            event = "message"
            if kind == "completed":
                image = str(o.get("image") or "").split("base64,")[-1] or None
            elif kind == "error" or o.get("status") == "error":
                e = o.get("error")
                failed = (e.get("message") if isinstance(e, dict) else None) or (e if isinstance(e, str) and not e.startswith("{") else None) \
                    or o.get("message") or o.get("detail") or "unknown"
                log(f"Streamed image route said: {line[5:].strip()[:300]}")
    except (OSError, httpclient.HTTPException) as e:
        # Broken off while it was read: the plain route is asked once (it may make the image a second time).
        if not image:
            log(f"Streamed image route: the answer broke off ({str(e)[:160]}); the plain route is asked")
            return None, (str(failed) if failed and "backend fail" not in str(failed).lower() else None)
    finally:
        r.close()
        r.tr_conn.close()
        with LOCK:
            JOB_CONNS.discard(r.tr_conn)
    if image and len(image) > 100:
        return image, None
    return None, (str(failed) if failed and "backend fail" not in str(failed).lower() else None)


def image_fail_said(reason):
    """As the app's imageFailSaid: the reasons known to come from a full NPU get what to do."""
    if any(k in reason.lower() for k in ("upload tcim tensor failed", "load hmm model failed")):
        return (f"{reason}. The NPU's memory was probably too full for this image: unload a model, or Unload all and load "
                "the models again, then try once more.")
    return reason


def run_video(j, say):
    s, jid = j["spec"], j["id"]
    make_room(jid, s["model"], say)
    say("starting the video")
    code, o = call_named("POST", "/v1/videos", s["body"], 120)
    vid = o.get("id") if isinstance(o, dict) else None
    if code >= 300 or not vid:
        raise RuntimeError(error_text(o) if code >= 300 else "The Tiiny didn't start the clip.")
    path = f"/v1/videos/{urllib.parse.quote(vid, safe='')}"
    started, last = time.time(), {}
    try:
        while time.time() - started < 3 * 3600:
            check_stop(jid, step_ok=False)
            time.sleep(5)
            try:
                code, last = call_json("GET", path, timeout=30)
            except Lost:
                continue
            if code == 404:
                raise RuntimeError("The Tiiny no longer has this clip.")
            st = (last or {}).get("status", "")
            if st in ("completed", "failed", "cancelled"):
                break
            say(f"rendering, {int(float((last or {}).get('progress') or 0))}%")
        if last.get("status") != "completed":
            raise RuntimeError(error_text(last) if last.get("error") else f"The video ended: {last.get('status') or 'too long'}")
        code, data = call("GET", path + "/content", timeout=600)
        if code >= 300 or len(data) < 1000:
            raise RuntimeError("The video was made but couldn't be downloaded.")
        return {"files": [save_file(jid, "video.mp4", data)]}, "a video"
    finally:
        try:
            call("DELETE", path, timeout=30)
        except Exception:
            pass


def run_speech(j, say):
    s, jid = j["spec"], j["id"]
    make_room(jid, s["model"], say)
    say("speaking")
    code, data = call("POST", "/v1/audio/speech", s["body"], 3600)
    if code >= 300:
        raise RuntimeError(data.decode("utf-8", "replace")[:300] or f"HTTP {code}")
    if len(data) < 500:
        # Said in words (2.9.12): the few bytes of a broken sound file were shown as garbled text.
        raise RuntimeError(f"The Tiiny answered without a usable sound file ({len(data)} bytes).")
    return {"files": [save_file(jid, "speech." + audio_ext(data), data)]}, "speech"


def plain_song(service, model):
    """A song model made in one request (AceStep, YuE2 and the others), not SongGeneration's preview and resume.
    [service]: the Tiiny's service name for it, "" when it gave none; then the model's name decides."""
    if service:
        return not service.startswith("SongGeneration")
    return "songgeneration" not in model.lower()


def run_music(j, say):
    s, jid = j["spec"], j["id"]
    model = s["model"]
    make_room(jid, model, say)
    cfg, seconds = dict(s["config"]), int(s.get("seconds", 60))
    # Which way the model is made, asked of the Tiiny now that it is loaded (2.9.27). The app's mark was taken as it
    # came: sent while the model wasn't loaded it was a guess, and a YuE2 song went the preview way and failed
    # (21 Dec: "config field preview_seconds is not supported by task text2music").
    service = ""
    try:
        code, info = call_json("GET", "/v1/music/info?model=" + urllib.parse.quote(model, safe=""), None, 20)
        if code < 300 and isinstance(info, dict):
            service = str(info.get("service_name") or "")
    except Exception as e:  # the name decides then
        log(f"Job {jid}: the Tiiny didn't say what kind of song model {model} is ({e}); going by its name")
    plain = plain_song(service, model)
    if plain != bool(s.get("plain")):
        log(f"Job {jid}: {model} is made {'in one request' if plain else 'with preview and resume'} "
            f"({'the Tiiny says ' + service if service else 'by its name'}); the app's mark said otherwise")

    def post(path, c, session=None):
        b = {"model": model, "config": c}
        if session:
            b["session_id"] = session
        return call_json("POST", "/v1/music/generate" + path, b, 3600)
    say("composing")
    if plain:
        code, o = post("", {**cfg, "seconds_total": seconds})
    elif seconds >= 240:
        code, o = post("/preview", {**cfg, "preview_seconds": 8})
        sid = o.get("session_id") if isinstance(o, dict) else None
        if code < 300 and sid:
            check_stop(jid)
            say("composing the full song")
            code, o = post("/resume", cfg, sid)
        elif code < 300:
            # No session to go on from (2.9.12): the 8-second preview isn't saved as if it were the song.
            raise RuntimeError("The Tiiny made the short preview but gave no session to make the full song from. Nothing was saved; try again.")
    else:
        code, o = post("/preview", {**cfg, "preview_seconds": seconds})
    if code >= 300:
        raise RuntimeError(error_text(o))
    if o.get("audio_data"):
        data = base64.b64decode(o["audio_data"])
    elif o.get("session_id"):
        code, data = call("GET", f"/v1/music/sessions/{urllib.parse.quote(o['session_id'], safe='')}/download?format=mp3", timeout=120)
        if code >= 300 or len(data) < 1000:
            raise RuntimeError("The song was made but couldn't be downloaded.")
    else:
        raise RuntimeError(error_text(o))
    return {"files": [save_file(jid, "song." + audio_ext(data), data)]}, "a song"


STREAM_IDLE_S = 240
# The wait for the first piece (2.9.12): a long prompt is read before anything is sent (twelve answers side by side for
# the grader), so the start gets as long as the Tiiny's own gateway allows; the 4 minutes apply between pieces.
FIRST_WORD_S = 600


def chat_streamed(jid, model, body, say, info=None):
    """A long answer, streamed: the Tiiny's gateway cuts a request that sends nothing for about 10 minutes (a long
    think, a long text), so the pieces keep the line busy. Returns (the answer without its thinking, seconds).
    [info], if given, gets "thought" (characters of thinking and answer), "finish" (why it ended: "length" = at
    max_tokens) and "tokens" (as the Tiiny counted them, when it says)."""
    body = dict(body, stream=True)
    t0 = time.monotonic()
    # The socket waits at most STREAM_IDLE_S for each piece: a model that thinks keeps sending; silence that long means
    # it's stuck (Qwen3.6 once stopped mid-answer with the NPU idle), so it ends here instead of after half an hour.
    code, r = call("POST", "/v1/chat/completions", body, max(FIRST_WORD_S, STREAM_IDLE_S), stream=True)
    text, thought, last, begun = [], 0, 0.0, False
    try:
        if code >= 300:
            raise RuntimeError(f"{model.split('/')[-1]}: HTTP {code}: {r.read(500).decode('utf-8', 'replace')}")
        for raw in r:
            check_stop(jid, step_ok=False)
            if JOB_STOP.get(jid) == "answer":
                # ⏩ Answer now (2.9.5): what's written so far is the answer.
                JOB_STOP.pop(jid, None)
                if info is not None:
                    info["finish"] = "answer-now"
                say("ending with what's written (Answer now)")
                break
            line = raw.decode("utf-8", "replace").strip()
            if not line.startswith("data:"):
                continue
            data = line[5:].strip()
            if data == "[DONE]":
                break
            try:
                o = json.loads(data)
                ch = (o.get("choices") or [{}])[0]
                d = ch.get("delta") or {}
            except (ValueError, AttributeError, IndexError):
                continue
            # A failure after the stream began comes as an error frame, then [DONE] (Tiiny's developer pages; 2.9.24).
            # It was skipped, and the cut answer passed for a whole one. Not "Lost": the connection is fine.
            failed = stream_error(o)
            if failed and stream_interrupted(o):
                raise Interrupted(f"The Tiiny broke off the answer of {model.split('/')[-1]}: another chat request came first.")
            if failed:
                raise RuntimeError(f"The Tiiny ended the answer of {model.split('/')[-1]} before its end: {failed}")
            if not begun:
                begun = True
                # The answer's own socket: http.client hands it to the response when the server closes at the end.
                for sock in (getattr(getattr(r.fp, "raw", None), "_sock", None), r.tr_conn.sock):
                    try:
                        sock.settimeout(STREAM_IDLE_S)
                    except (AttributeError, OSError):
                        pass
            count_tokens(o)
            if info is not None:
                if ch.get("finish_reason"):
                    info["finish"] = ch["finish_reason"]
                if isinstance(o.get("usage"), dict) and o["usage"].get("completion_tokens"):
                    info["tokens"] = o["usage"]["completion_tokens"]
            if d.get("content"):
                text.append(d["content"])
            # Tool calls come in pieces (the review's lookups, 2.6.4): gathered per index into info["calls"].
            if info is not None and isinstance(d.get("tool_calls"), list):
                slots = info.setdefault("calls", {})
                for tc in d["tool_calls"]:
                    if not isinstance(tc, dict):
                        continue
                    slot = slots.setdefault(int(tc.get("index") or 0), {"id": "", "name": "", "args": ""})
                    if tc.get("id"):
                        slot["id"] = tc["id"]
                    f = tc.get("function") or {}
                    if f.get("name") and slot["name"] != f["name"]:
                        slot["name"] += f["name"]
                    if isinstance(f.get("arguments"), str):
                        slot["args"] += f["arguments"]
            thought += len(d.get("reasoning_content") or d.get("reasoning") or "") + len(d.get("content") or "")
            if info is not None:
                info["thought"] = thought
            if time.monotonic() - last > 5:
                last = time.monotonic()
                say(f"writing ({thought // 1000}k characters)")
    except TimeoutError:
        raise Lost(f"No word from {model.split('/')[-1]} for {(STREAM_IDLE_S if begun else max(FIRST_WORD_S, STREAM_IDLE_S)) // 60} minutes: it seems stuck.")
    except OSError as e:
        raise Lost(f"Lost the connection to the Tiiny ({e}).")
    finally:
        r.close()
        r.tr_conn.close()
        with LOCK:
            JOB_CONNS.discard(r.tr_conn)
    return clean("".join(text)), time.monotonic() - t0


def interrupt_stuck():
    """Ends what the Tiiny is still working on (TiinyOS's "interrupt all tasks"), so a stuck model is free again without
    reloading it. Not while the phone uses the Tiiny (hold): that would end its chat answer or test as well."""
    if held():
        log("Not interrupting: the phone is using the Tiiny.")
        return
    try:
        code, _ = call("POST", "/api/v1/models/interrupt_all", {}, timeout=30)
        log(f"Interrupted what the Tiiny was still working on (HTTP {code}).")
    except Exception as e:  # noqa: BLE001 - asking again works without it, as before
        log(f"Interrupting failed ({e}); asking again anyway.")


# How chat_streamed words an answer the Tiiny ended with an error frame of its own (see there).
ENDED_EARLY = "before its end"


def chat_streamed_retry(jid, model, body, say, info=None):
    """chat_streamed with two tries more on a 5xx (a just-loaded model, the Tiiny busy for a moment), and asked again
    when the Tiiny broke the answer off for another chat request (2.9.24; up to INTERRUPTED_TRIES times, after 15 to
    60 s each). An answer the Tiiny ended before its end with an error of its own ("Upstream chat stream failed",
    "… timed out waiting for data") is asked once more after 10 s (2.9.49): on 26 Dec 2026 two tasks of a Quality
    test stayed without an answer for it, one of them while the phone had the Tiiny speak."""
    retry, broken, ended = 0, 0, 0
    while True:
        try:
            return chat_streamed(jid, model, body, say, info)
        except Interrupted as e:
            broken += 1
            if broken > INTERRUPTED_TRIES:
                raise RuntimeError(f"{model.split('/')[-1]}: the Tiiny broke the answer off {broken} times for other chat requests; given up.")
            wait = min(15 * broken, 60)
            log(f"{e} Asking again in {wait} s ({broken} of {INTERRUPTED_TRIES}).")
            check_stop(jid, step_ok=False)
            time.sleep(wait)
            continue
        except Lost as e:
            # Stuck once: asked again (the model reloaded if it's gone); stuck twice: given up, the test goes on.
            if "seems stuck" not in str(e) or retry >= 1:
                raise
            log(f"{model.split('/')[-1]}: {e} Asking again.")
            interrupt_stuck()
            if model not in running_ids():
                make_room(jid, model, say)
        except RuntimeError as e:
            if ENDED_EARLY in str(e) and ended == 0:
                ended = 1
                log(f"{str(e).rstrip('.')}. Asking once more in 10 s.")
                check_stop(jid, step_ok=False)
                time.sleep(10)
                continue
            if "HTTP 5" not in str(e) or retry == 2:
                raise
        check_stop(jid, step_ok=False)
        time.sleep(10 * (retry + 1))
        retry += 1


def holds_list(text):
    """The answer holds a list with an object in it (after any thinking): [ … { … ] . By its brackets only, not by
    reading it: the app reads a list more forgivingly than json.loads (a comma too many), and a list it could have
    read must never go unchecked, since unchecked tasks aren't used."""
    t = clean(text)
    a, b = t.find("["), t.rfind("]")
    return 0 <= a < b and "{" in t[a:b]


def run_chat(j, say):
    s, jid = j["spec"], j["id"]
    make_room(jid, s["model"], say)
    if isinstance(s.get("rounds"), list):
        return chat_rounds(jid, s, say)
    say("writing")
    body = {"model": s["model"], "max_tokens": int(s.get("max_tokens", 4000)), "priority": LOW_PRIORITY,
            "messages": [{"role": "system", "content": s.get("system") or system()}, {"role": "user", "content": s["prompt"]}]}
    if s.get("thinking") == "off":
        thinking_off(body, s["model"])  # a long answer (a fresh set of tasks) that long thinking left no room for
    qwen_sampling(body, s["model"], s.get("thinking") != "off")
    info = {}
    text, secs = chat_streamed_retry(jid, s["model"], body, say, info)
    if info.get("finish") == "answer-now":
        text = (text + "\n\n" if text else "") + "(Ended with ⏩ Answer now" + ("." if text else " while it was still thinking: no answer written yet.") + ")"
    if not text:
        raise RuntimeError("The model sent an empty answer (its thinking may have used up all its room).")
    out = {"text": text, "secs": secs}
    # A second model checks what the first wrote (2.9.40; a new Quality set's tasks, sent by app 5.8.101): its reply
    # goes back beside the answer. Its failing costs the check, not the answer.
    chk = s.get("check")
    if isinstance(chk, dict) and isinstance(chk.get("model"), str) and chk["model"]:
        name = str(chk.get("name") or chk["model"].split("/")[-1])
        # 2.9.54: an answer that holds no list isn't checked, where the app says the check needs one ("needs": "list";
        # a new Quality set's tasks). On 28 Dec 2026 a checker worked twelve minutes on a reply the app then couldn't
        # read as tasks.
        if chk.get("needs") == "list" and not holds_list(text):
            log(f"{name} doesn't check the answer: it holds no list the check could work through")
            out["check_skipped"] = "no list"
            return out, "an answer"
        try:
            check_stop(jid)
            make_room(jid, chk["model"], say)
            say(f"{name} checks it")
            body2 = {"model": chk["model"], "max_tokens": int(chk.get("max_tokens", 8000)), "priority": LOW_PRIORITY,
                     "messages": [{"role": "system", "content": str(chk.get("system") or "")},
                                  # 2.9.55: "tail" after the answer (app 5.8.146: the tasks in use before, checked too).
                                  {"role": "user", "content": str(chk.get("head") or "") + text + str(chk.get("tail") or "")}]}
            if isinstance(chk.get("seed"), int) and not isinstance(chk.get("seed"), bool):
                body2["seed"] = chk["seed"]
            qwen_sampling(body2, chk["model"], True)
            checked, _ = chat_streamed_retry(jid, chk["model"], body2, say, {})
            if not checked:
                # 2.9.58: an empty check is asked once more without thinking, and said. On 30 Dec 2026 a checker worked
                # 30 minutes (about its whole room at its speed) and sent nothing; the answer then went back with no
                # word of a checker, and the app said "there was no second model to check them".
                log(f"{name}'s check came back empty (its thinking may have used up its room): asked once more without thinking")
                say(f"{name} checks it again, without thinking")
                body3 = {k: v for k, v in body2.items() if k not in ("temperature", "top_p")}
                thinking_off(body3, chk["model"])
                qwen_sampling(body3, chk["model"], False)
                checked, _ = chat_streamed_retry(jid, chk["model"], body3, say, {})
            if checked:
                out["check"], out["check_by"] = checked, name
            else:
                log(f"{name}'s check came back empty again; the answer goes back unchecked")
                out["check_by"] = name
        except (Stopped, NightOver):
            raise
        except Exception as e:  # noqa: BLE001
            check_stop(jid, False)
            log(f"{name} couldn't check the answer ({e}); it goes back unchecked")
            out["check_by"] = name
    return out, "an answer"
