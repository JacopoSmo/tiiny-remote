"""Tiiny Remote NAS agent, part: The model: loading, and room on the NPU.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

# ---------- the model ----------

# How long a load may take before the agent makes more room and tries again. 100% of the NPU loads and works (30 Nov:
# Arete + Qwen3.5-9B + d3-lite + the small ones), but Sage 48% + Qwen3.8 52% once never finished: so no rule on the
# share, only this: a load that hangs gets one other model unloaded, the first in the room order that takes 10% or
# more (2.9.25; the biggest other until then), and once more.
LOAD_PATIENCE_S = 5 * 60


NPU_MARGIN = 1.0  # what a load leaves free at least: filled to exactly 100%, it hangs


def model_lists(timeout=30, **kw):
    """What the Tiiny says is on its NPU, read in one place (2.10.4): its instances running and about to load, and the
    two lists of names beside them. Each a list, empty when the Tiiny names none."""
    r = tiiny("/api/v1/models/running", timeout=timeout, **kw)
    inst = r.get("instances") if isinstance(r.get("instances"), dict) else {}
    return tuple(x if isinstance(x, list) else [] for x in (inst.get("running"), inst.get("pending"), r.get("running"), r.get("pending")))


def shares_other(model):
    """The loaded models but [model] and their NPU shares."""
    shares = {x.get("model_id"): float(x.get("npu_usage") or 0) for x in model_lists()[0]
              if isinstance(x, dict) and x.get("model_id") and x.get("model_id") != model}
    if shares and max(shares.values()) == 0:
        listed = {x.get("id") or x.get("model_id"): float(x.get("npu_usage") or 0) for x in tiiny("/api/v1/models/", timeout=30).get("data") or []
                  if isinstance(x, dict)}
        shares = {k: listed.get(k, 0) for k in shares}
    return shares


def smallest_other(model, need):
    """The loaded model (not [model]) with the smallest NPU share of at least [need]; None if there's none."""
    try:
        fit = {k: v for k, v in shares_other(model).items() if v >= need}
        return min(fit, key=fit.get) if fit else None
    except Exception:
        return None


def keep_ids():
    """The models the app keeps loaded for Chat and Code (2.7.7): its helper (while on) and the d3 decision model
    (Thinking on Auto); making room unloads them last."""
    ids, prefixes = set(), set()
    for c in configs().values():
        k = (c or {}).get("keep") or {}
        ids |= {x for x in (k.get("ids") or [])[:8] if isinstance(x, str)}
        prefixes |= {x for x in (k.get("prefixes") or [])[:8] if isinstance(x, str) and x}
    if prefixes:
        try:
            ids |= {m for m in running_ids() if m.startswith(tuple(prefixes))}
        except Exception:
            pass
    return ids


CHAT_KINDS = ("Text Generation", "Image-Text-to-Text")
NOT_MAIN = re.compile(r"(?i)\bd3\b|d3-|-pe-|classif|knowline")
MAIN_FROM = 20.0  # a model of unknown kind counts as a main model from this share of the NPU on


def roles(shares=None):
    """Who is who among the loaded models, for the one room order (2.9.19): (helper, deciders, mains). The helper as the
    app names it ("keep.helper", app 5.8.65; an older app names none, and its helper then counts with the decision
    models). The decision models: the rest of what the app keeps ready. The main models: the chat models by the Tiiny's
    own list; when that can't be asked, any other model with [MAIN_FROM] % of the NPU or more."""
    helper = ""
    for c in configs().values():
        h = ((c or {}).get("keep") or {}).get("helper")
        if isinstance(h, str) and h:
            helper = h
    deciders = keep_ids() - {helper}
    try:
        kinds = {str(x.get("id") or x.get("model_id") or ""): str(x.get("type") or "")
                 for x in tiiny("/api/v1/models/", timeout=30).get("data") or [] if isinstance(x, dict)}
    except Exception:
        kinds = {}
    if any(kinds.values()):
        mains = {k for k, v in kinds.items() if v in CHAT_KINDS and not NOT_MAIN.search(k)}
    else:  # a Tiiny that names no kinds, or can't be asked
        mains = {k for k, v in (shares or {}).items() if v >= MAIN_FROM}
    return helper, deciders, mains - {helper} - deciders


def room_order(shares, need, helper="", deciders=frozenset(), mains=frozenset(), stay=frozenset(), reload=None):
    """As the app (Tools.roomOrder, 5.8.65; the user's rule of 18 Dec 2026): the one order in which models make room.
    1 the helper; 2 the decision model (d3-lite), only when the helper goes out before it (its reload was dropped 3 of
    3 times beside the loaded helper and held 7 of 7 times with the helper loaded after it); without a helper to go
    first it comes after the other small models; 3 the other models that aren't a main chat model, the largest first;
    4 the main chat models; 5 [stay], what the job itself needs, only when all of that isn't enough. Taken in that order
    until [need] % is free; then what isn't needed after all stays loaded, the smallest first (the helper only when no
    decision model goes). [] if nothing is to be freed, or even all can't. (Until 2.9.18: the smallest that frees enough, the helper and d3 last.)"""
    if need <= 0:
        return []
    # Among equals (the same share in whole percent, 2.9.32; by name before) the one quickest to load again goes
    # first, one with no measured loading time after the measured ones. [reload]: model -> seconds (load_usual).
    reload = load_usual() if reload is None else reload
    by_size = lambda k: (-int(shares[k] + 0.5), reload.get(k, float("inf")), k)  # noqa: E731  (halves up, as the app rounds)
    h = helper if helper in shares and helper not in stay else ""
    dec = sorted((k for k in shares if k in deciders and k != h and k not in stay), key=by_size)
    main = sorted((k for k in shares if k in mains and k != h and k not in deciders and k not in stay), key=by_size)
    small = sorted((k for k in shares if k != h and k not in dec and k not in main and k not in stay), key=by_size)
    last = sorted((k for k in shares if k in stay), key=by_size)
    order = ([h] if h else []) + (dec + small if h else small + dec) + main + last
    picked, freed = [], 0.0
    for k in order:
        if freed >= need:
            break
        picked.append(k)
        freed += shares[k]
    if freed < need:
        return []
    # The helper only stays when no decision model goes (2.9.27, as the app 5.8.83): smallest first alone kept a
    # helper smaller than d3-lite loaded and sent d3-lite out beside it.
    for k in sorted(picked, key=lambda k: shares[k]):
        if k != h and freed - shares[k] >= need:
            picked.remove(k)
            freed -= shares[k]
    if h and h in picked and not any(k in dec for k in picked) and freed - shares[h] >= need:
        picked.remove(h)
    return picked


def back_order(models, sizes=None, role=None):
    """As the app (Tools.backOrder, 5.8.65): the one order in which models are loaded (back). The small ones the largest
    first (so the decision model before the tiny ones), then the main chat models, the helper last; one of unknown size
    after the known. (2.9.12 to 2.9.18: the smallest first.)"""
    models = list(dict.fromkeys(models))
    if len(models) < 2:
        return models
    sizes = npu_sizes() if sizes is None else sizes
    helper, deciders, mains = role if role is not None else roles(sizes)
    by_size = lambda m: (not sizes.get(m), -(sizes.get(m) or 0), m)  # noqa: E731
    last = [m for m in models if m == helper]
    main = sorted((m for m in models if m in mains and m not in last and m not in deciders), key=by_size)
    return sorted((m for m in models if m not in last and m not in main), key=by_size) + main + last


def first_to_go(model, shares=None, role=None):
    """The loaded model (not [model]) that goes for a load that hung (2.9.25): the first in the one room order (the
    helper, then the decision model, the other small models the largest first, the main chat models) that takes 10%
    of the NPU or more, since a model of a percent or two frees too little to matter; none that big: the first with
    any share. None if nothing loaded beside [model] has a share. (Until 2.9.24: the biggest other model, the helper
    and d3 last, the opposite of the order everything else goes by. On 19 Dec 2026 a small model's start failed
    until the helper was out.)"""
    try:
        shares = shares_other(model) if shares is None else shares
        # Everything that has a share, in the order it would go.
        order = room_order(shares, sum(shares.values()) - 1e-6, *(roles(shares) if role is None else role))
        return next((k for k in order if shares[k] >= HUNG_FROM), order[0] if order else None)
    except Exception:
        return None


# --- fits learnt from failed starts (2.9.28, as the app from 5.8.84) ---
# A start can fail on a nearly full NPU though the Tiiny said the model fits (19 Dec 2026: d3-lite three times at 96%
# registered with 6.4 GB free). Per model the agent keeps the most free NPU memory at which the Tiiny dropped its
# load. Before its next load into that much free memory or less, one model goes first (first_to_go, the one room
# order), instead of a try that is known to fail. A start that works at that level or lower clears the entry.
FITS_F = os.path.join(DATA, "fits.json")


def fits_after_fail(had, free):
    """The entry after a dropped load with [free] GB free: the largest such figure."""
    return max(had or 0.0, free)


def fits_room_first(had, free):
    """Make room before the load? Yes when a start was dropped before with this much free memory or more."""
    return had is not None and free is not None and free <= had


def fits_after_load(had, free):
    """The entry after a start that worked with [free] GB free: gone when it worked at that level or lower."""
    return None if fits_room_first(had, free) else had


def fits_get(model):
    with LOCK:
        v = (load(FITS_F, {}).get(CTX.app) or {}).get(model)
    return float(v) if isinstance(v, (int, float)) else None


def fits_set(model, value):
    with LOCK:
        all_ = load(FITS_F, {})
        mine = dict(all_.get(CTX.app) or {})
        if value is None:
            mine.pop(model, None)
        else:
            mine[model] = round(float(value), 2)
        all_[CTX.app] = mine
        save(FITS_F, all_)


def npu_free_gb():
    """Free NPU memory in GB as the Tiiny measures it, or None when it doesn't say."""
    try:
        s = tiiny("/api/v1/npu/status", timeout=10, retries=False)
        dev = s["devices"][0] if isinstance(s.get("devices"), list) and s.get("devices") else {}
        used, total = dev.get("mem_used_mb"), dev.get("mem_total_mb")
        if isinstance(used, (int, float)) and isinstance(total, (int, float)) and total:
            return (total - used) / 1024.0
    except Exception:
        pass
    return None


HUNG_FROM = 10  # % of the NPU: what a load that hung has unloaded is at least this big, where such a model is loaded


RUNNING_SEEN = {}  # the Tiiny's address -> (when asked, the loaded models): shared by the watchers (2.9.5)


def running_ids(max_age=0):
    """The models loaded right now (TiinyOS: {"instances": {"running": [{"model_id": …}], "pending": […]}}). [max_age]
    seconds (2.9.5): the watchers and the load-ahead take an answer that recent instead of asking again; jobs, which act
    on it, always ask (max_age 0). Every answer is kept for them."""
    key = (config().get("tiiny") or {}).get("url", "")
    seen = RUNNING_SEEN.get(key)
    if max_age and seen and time.time() - seen[0] < max_age:
        return set(seen[1])
    ids = {m.get("model_id") for m in model_lists()[0] if isinstance(m, dict) and m.get("model_id")}
    RUNNING_SEEN[key] = (time.time(), frozenset(ids))
    return ids


LOAD_WAIT_S = 6 * 60  # an automation waits this long, from its start on, for a model to load


def pick_model(a, started):
    want = a.get("model", "")
    # Ready ones only (2.10.2): a model is listed as running from the moment it starts to load, and answers "not loaded"
    # until it is through. One that is loading is waited for.
    run_ids = ready_ids()
    if not want:
        # A loaded chat model; never a speech-to-text, OCR, embedding… model that happens to be loaded (Always ready).
        # By the Tiiny's own list where it says what a model is (2.9.10: the names alone let Parakeet, a speech model,
        # through, and the run failed with "does not support chat"); by the name where it doesn't.
        not_chat = re.compile(r"(?i)asr|ocr|embed|rerank|tts|voice|speech|image|video|trellis|music|song|ace-step|foundation-1|doclayout|"
                              r"parakeet|whisper|transcri|kokoro|supertonic|vibevoice|voxcpm|moss|classif|knowline|clef|d3\b|d3-|-pe-")
        try:
            kinds = {x.get("id") or x.get("model_id"): str(x.get("type") or "") for x in tiiny("/api/v1/models/", timeout=30).get("data") or [] if isinstance(x, dict)}
        except Exception:
            kinds = {}
        chat = tiiny("/v1/models", timeout=30).get("data", [])
        fitting = []
        for m in chat:
            mid = m.get("id", "")
            kind = kinds.get(mid, "")
            # The Tiiny's type decides where it gives one (a chat model with "voice" in its name is a chat model); the
            # decision models and prompt enhancers are listed as text models too, so those go by the name. No type: by
            # the name alone, as before.
            fits = (kind in CHAT_KINDS and not NOT_MAIN.search(mid)) if kind else not not_chat.search(mid)
            if fits:
                fitting.append(mid)
        while True:
            for mid in fitting:
                if mid in run_ids:
                    return mid
            if not set(fitting) & listed_ids() or time.time() - started >= LOAD_WAIT_S:
                break
            auto_sleep(5)
            run_ids = ready_ids()
        raise RuntimeError("No chat model is loaded on the Tiiny. Load one, or choose a model for this automation.")
    if want in run_ids:
        return want
    if want in listed_ids():  # being loaded already, by the phone say
        return wait_ready(want, started)
    if not a.get("load_model", True):
        raise RuntimeError(f"{want} isn't loaded, and loading it is turned off for this automation.")
    q = urllib.parse.quote(want, safe="")
    plan = tiiny(f"/api/v1/models/{q}/unload_candidate", timeout=30)
    if plan.get("unload_required"):
        # "May unload other models" on this automation (2.9.17; the app's switch since 5.8.54, on the phone only until
        # now): room is made as for a night job, and run() loads the models back afterwards.
        if not a.get("may_unload"):
            raise RuntimeError(f"{want} needs more NPU room than is free; this automation may not unload other models "
                               f"(its switch \"May unload other models\" is off).")
        if tiiny_in_use():
            raise RuntimeError(f"{want} needs other models unloaded, but the Tiiny is in use right now (the phone, or an "
                               f"answer being written): nothing is unloaded meanwhile, so this run didn't happen.")
        name = a.get("name", "") or "an automation"
        log(f"{name}: making room for {want.split('/')[-1]} (it may unload other models)")
        make_room(None, want, lambda m: log(f"{name}: {m}"))
        return want
    tiiny(f"/api/v1/models/{q}/launch", {"model_id": want}, timeout=120)
    return wait_ready(want, started)


def wait_ready(want, started):
    """An automation's model, once it is through loading."""
    while time.time() - started < LOAD_WAIT_S:
        auto_sleep(5)  # ■ Stop ends the wait too (2.9.29)
        if want in ready_ids():
            return want
    raise RuntimeError(f"{want} didn't finish loading.")


def tiiny_in_use():
    """The phone holds the Tiiny, or its NPU is working for someone right now: nothing is unloaded then. A Tiiny that
    doesn't say counts as free (the unloading itself would fail and say so)."""
    if held():
        return True
    try:
        return tiiny_busy()
    except Exception:
        return False


def put_back_after(a, before):
    """After an automation that may unload other models: what was loaded [before] it is loaded again, and its own
    model goes if it wasn't among them. Only when something of before is missing: a model loaded into free room
    stays, as it always did."""
    if before is None:
        return
    try:
        if not before - running_ids():
            return
        name = a.get("name", "") or "an automation"
        log(f"{name}: loading back what made room for its model")
        load_back(sorted(before), lambda m: log(f"{name}: {m}"))
    except Exception as e:
        log(f"Models back after {a.get('name', '')}: {e}")
