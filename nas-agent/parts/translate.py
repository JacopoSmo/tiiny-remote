"""Tiiny Remote NAS agent, part: The Translate test.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

def translate_grade_prompt(src, dst, items, scale):
    """The grader's prompt for one direction, word for word as the app's TranslateTest.gradePrompt. [items]: (the
    source text, what must be right, the translation)."""
    out = [f"Source language: {src}. Target language: {dst}.", ""]
    for n, (text, key, got) in enumerate(items, 1):
        out += [f"{n}. Source: {text}", f"   Must get right: {key}", f"   Translation: {got}", ""]
    out.append(scale.replace("{language}", dst))
    return "\n".join(out)


def translate_marks(reply, n):
    """The marks for items 1..n from the grader's answer ({"1": {"mark": 8, "why": "…"}, …}), as the app's
    TranslateTest.parseMarks: (mark 0-10 or None, a few words why) each. A mark outside 0-10 is no mark."""
    def mark(v):
        if isinstance(v, bool) or not isinstance(v, (int, float)):
            try:
                v = float(str(v).strip())
            except ValueError:
                return None
        return float(v) if 0 <= v <= 10 else None
    o = None
    a, b = reply.find("{"), reply.rfind("}")
    if 0 <= a < b:
        try:
            o = json.loads(reply[a:b + 1])
        except ValueError:
            o = None
    out = []
    for k in range(1, n + 1):
        v = o.get(str(k)) if isinstance(o, dict) else None
        if isinstance(v, dict):
            out.append((mark(v.get("mark")), str(v.get("why") or "")[:200]))
        elif v is not None:
            out.append((mark(v), ""))
        else:
            m = re.search(r'"?' + str(k) + r'"?\s*:\s*\{[^{}]*?"mark"\s*:\s*"?(\d+(?:\.\d+)?)', reply)
            out.append((mark(m.group(1)) if m else None, ""))
    return out


TRANSLATE_ROOM = 600  # tokens for one translation of one to three sentences, and for one direction's marks


def run_translate(j, say):
    """The Translate test (2.9.37): each model alone on the Tiiny translates the app's fixed texts (one to three
    sentences, rising levels; four or five a language) in every direction between the chosen languages, with the
    Translate page's own prompt, the app's fixed seed and temperature 0 (2.9.38: two runs gave two translations);
    then the grader marks each direction's translations against the app's key (what must be right), 0 to 10 each.
    The grader's own translations are marked by the second grader where the app named one. Texts, prompts and the
    scale all come with the job, so the phone's run and this one ask the same. Each finished direction is kept."""
    s = j["spec"]
    models = [m for m in (s.get("models") or []) if isinstance(m, dict) and isinstance(m.get("id"), str) and m["id"]]
    texts = s.get("texts") if isinstance(s.get("texts"), dict) else {}
    systems = s.get("systems") if isinstance(s.get("systems"), dict) else {}
    langs = [x for x in (s.get("langs") or []) if isinstance(x, str) and isinstance(texts.get(x), list) and texts[x] and systems.get(x)]
    pairs = [(a, b) for a in langs for b in langs if a != b]
    judge, judge2 = s.get("judge") or {}, s.get("judge2") or {}
    seed = s.get("seed") if isinstance(s.get("seed"), int) else None
    if not models or not pairs or not judge.get("id"):
        raise RuntimeError("The Translate test needs models, two languages at least and a grader.")
    part = partial_of(j["id"])
    answers = {k: dict(v) for k, v in (part.get("answers") or {}).items() if isinstance(v, dict)}  # model -> "a>b" -> texts
    took = {k: dict(v) for k, v in (part.get("took") or {}).items() if isinstance(v, dict)}        # model -> "a>b" -> seconds
    out = [r for r in part.get("results") or [] if isinstance(r, dict) and r.get("id") and r.get("from") and r.get("to")]
    errors = []

    def keep():
        partial_keep(j["id"], {"answers": answers, "took": took, "results": list(out)})

    for i, m in enumerate(models):
        check_stop(j["id"])
        mine, mine_took = answers.setdefault(m["id"], {}), took.setdefault(m["id"], {})
        todo = [p for p in pairs if f"{p[0]}>{p[1]}" not in mine]
        if not todo:
            continue

        def say_m(msg, i=i, m=m):
            say((f"model {i + 1} of {len(models)}, " if len(models) > 1 else "") + f"{m.get('name', m['id'])}: {msg}")
        try:
            only_loaded(j["id"], [m["id"]], say_m)
            for k, (a, b) in enumerate(todo):
                check_stop(j["id"])
                say_m(f"{a} to {b} ({k + 1} of {len(todo)})")
                began, got, why = time.time(), [], ""
                phone_first(j["id"], say_m)
                while len(got) < len(texts[a]):
                    t = texts[a][len(got)]
                    try:
                        got.append(chat_once(m["id"], str(systems[b]), str(t.get("text", "")), TRANSLATE_ROOM, timeout=300, seed=seed, temperature=0))
                    except (Stopped, NightOver):
                        raise
                    except Exception as e:  # noqa: BLE001
                        check_stop(j["id"], False)
                        if taken_away(j["id"], [m["id"]], say_m):
                            continue  # the same text once more (2.9.42)
                        got.append("")
                        why = str(e)[:200]
                if not any(got):
                    raise RuntimeError(f"{a} to {b}: {why or 'no answer'}")
                mine[f"{a}>{b}"], mine_took[f"{a}>{b}"] = got, round(time.time() - began, 1)
                keep()
        except (Stopped, NightOver):
            raise
        except Exception as e:  # noqa: BLE001
            check_stop(j["id"], False)
            log(f"Translate test, {m.get('name')}: {e}")
            errors.append(f"{m.get('name', m['id'])}: {str(e)[:200]}")
    graded = {(r["id"], r["from"], r["to"]) for r in out}
    for g in [x for x in (judge, judge2) if x.get("id")]:
        mine = [(m, a, b) for m in models for (a, b) in pairs
                if (m["id"], a, b) not in graded and f"{a}>{b}" in answers.get(m["id"], {})
                and (judge2 if m["id"] == judge["id"] and judge2.get("id") else judge)["id"] == g["id"]]
        if not mine:
            continue
        gname = g.get("name", g["id"])

        def say_g(msg, gname=gname):
            say(f"{gname} grades: {msg}")
        try:
            only_loaded(j["id"], [g["id"]], say_g)
        except (Stopped, NightOver):
            raise
        except Exception as e:  # noqa: BLE001
            check_stop(j["id"], False)
            log(f"Translate test, the grader {gname}: {e}")
            errors.append(f"{gname} couldn't grade: {str(e)[:200]}")
            continue
        for k, (m, a, b) in enumerate(mine):
            check_stop(j["id"])
            say_g(f"{m.get('name', m['id'])}, {a} to {b} ({k + 1} of {len(mine)})")
            got = answers[m["id"]][f"{a}>{b}"]
            asked = [n for n, x in enumerate(got) if x]
            prompt = translate_grade_prompt(a, b, [(str(texts[a][n].get("text", "")), str(texts[a][n].get("key", "")), got[n]) for n in asked], str(s.get("grade_scale", "")))
            phone_first(j["id"], say_g)
            began, marks, why, tries = time.time(), [], "", 0
            while tries < 2:  # an answer without one readable mark is asked for once more
                tries += 1
                try:
                    marks = translate_marks(chat_once(g["id"], str(s.get("grade_system", "")), prompt, TRANSLATE_ROOM, timeout=300, seed=seed, temperature=0), len(asked))
                except (Stopped, NightOver):
                    raise
                except Exception as e:  # noqa: BLE001
                    check_stop(j["id"], False)
                    if taken_away(j["id"], [g["id"]], say_g):
                        tries -= 1
                        continue
                    marks, why = [], str(e)[:200]
                if any(x[0] is not None for x in marks):
                    break
            if not any(x[0] is not None for x in marks):
                errors.append(f"{m.get('name', m['id'])}, {a} to {b}: not graded ({why or 'no mark in the answer of ' + gname})")
                continue
            # An item the answer held no mark for is asked again by itself, once (2.9.39: 5 of 1,248 stayed without one).
            for k2, n in enumerate(asked):
                if k2 < len(marks) and marks[k2][0] is not None:
                    continue
                check_stop(j["id"])
                one = translate_grade_prompt(a, b, [(str(texts[a][n].get("text", "")), str(texts[a][n].get("key", "")), got[n])], str(s.get("grade_scale", "")))
                try:
                    again = translate_marks(chat_once(g["id"], str(s.get("grade_system", "")), one, TRANSLATE_ROOM, timeout=300, seed=seed, temperature=0), 1)[0]
                except (Stopped, NightOver):
                    raise
                except Exception:  # noqa: BLE001
                    check_stop(j["id"], False)
                    again = (None, "")
                marks = (marks + [(None, "")] * len(asked))[:len(asked)]
                marks[k2] = again
            by = dict(zip(asked, marks))
            out.append({"id": m["id"], "name": m.get("name", m["id"]), "from": a, "to": b,
                        # A text the model gave no translation for is a 0, without asking the grader.
                        "marks": [by[n][0] if n in by else 0.0 for n in range(len(got))], "whys": [by[n][1] if n in by else "no translation" for n in range(len(got))],
                        "texts": [x[:400] for x in got], "judge": gname, "judge_id": g["id"],
                        "took": took.get(m["id"], {}).get(f"{a}>{b}"), "graded_s": round(time.time() - began, 1)})
            graded.add((m["id"], a, b))
            keep()
    return {"results": out, "errors": errors}, f"{len(out)} of {len(models) * len(pairs)} directions graded"
