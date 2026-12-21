"""Every button says what it does on a long press (5.8.25): BtnLabel(…, note = "…"), DangerButton/StopButton(…, note =
"…"), or Modifier.hint("…") on the button or chip, in every file. A chip or dropdown that only shows one value of its
labelled row (a size, a tag, a day) carries /* value chip */ instead: the row says what it is.
Cancel, Close and OK need none. Fails the build for a button without one in a checked file."""
import pathlib
import re
import sys

sys.path.insert(0, str(pathlib.Path(__file__).parent))
from sign_hints import call_span  # noqa: E402

# Every page is done (5.8.26): every file is checked.
PLAIN = {"Cancel", "Close", "OK"}
BUTTONS = r"\b(TextButton|Button|OutlinedButton|FilterChip|AssistChip)\("


def main():
    root = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "app/src/main")
    bad = []
    files = sorted(root.rglob("*.kt"))
    for f in files:
        src = f.read_text(encoding="utf-8")
        for m in re.finditer(BUTTONS, src):
            before = src[max(0, m.start() - 12):m.start()]
            if "fun " in before or "import" in src[src.rfind("\n", 0, m.start()):m.start()]:
                continue
            args, body = call_span(src, m.start())
            whole = args + body
            # A note is a named argument ("…, note = "), not a variable called note that the button's code sets
            # (5.8.85: "Restore and close" passed because its onClick assigns one).
            if "hint(" in args or re.search(r"[,(]\s*note = ", whole) or "/* its long-press note = " in whole or "/* value chip */" in args:
                continue  # a value chip only picks one value of its labelled row (a size, a tag): the row says what it is
            word = re.search(r'BtnLabel\(\s*"([^"]*)"', whole)
            if word and word.group(1) in PLAIN:
                continue
            # A chip's label is in its arguments, a button's in its content.
            if m.group(1) == "FilterChip" and "dayNames" in args:
                continue  # Mon … Sun: the day is its own note
            line = src.count("\n", 0, m.start()) + 1
            bad.append(f"{f}:{line}: {m.group(1)} {(body or args).strip()[:70]}")
        for m in re.finditer(r"\b(DangerButton|StopButton|SearchButton)\(", src):
            args, _ = call_span(src, m.start())
            if "note" not in args and not (m.group(1) == "SearchButton" and '"' in args):
                bad.append(f"{f}:{src.count(chr(10), 0, m.start()) + 1}: {m.group(1)} without a note")
        for m in re.finditer(r"\bSearchButton \{", src):
            bad.append(f"{f}:{src.count(chr(10), 0, m.start()) + 1}: SearchButton without its own note")
    # A note added to a button that already had a modifier must be chained onto it: two "modifier =" don't compile
    # (5.8.26: found by CI only after the push). Checked in every file.
    for f in sorted(root.rglob("*.kt")):
        src = f.read_text(encoding="utf-8")
        for m in re.finditer(r"\b(TextButton|Button|OutlinedButton|FilterChip|AssistChip|IconButton|DangerButton|StopButton)\(", src):
            args, _ = call_span(src, m.start())
            depth, top = 0, []
            for ch in args[1:-1]:
                if ch in "({[":
                    depth += 1
                elif ch in ")}]":
                    depth -= 1
                top.append(ch if depth == 0 else " ")
            if len(re.findall(r"\bmodifier\s*=", "".join(top))) > 1:
                bad.append(f"{f}:{src.count(chr(10), 0, m.start()) + 1}: {m.group(1)} with two modifiers")
    # A note must fit its chip (5.8.76). A chip drawn in a loop whose label may be a pictogram alone (choiceLabel,
    # TagText) needs a note that differs per chip: one written out once says the same for all of them (Models' six
    # filter chips all read "Only models of this kind"; Code's Learn showed Ask's). And Chips(…) given such labels
    # needs notes = ….
    for f in files:
        src = f.read_text(encoding="utf-8")
        for m in re.finditer(r"\b(FilterChip|AssistChip)\(", src):
            args, body = call_span(src, m.start())
            whole = args + body
            if "choiceLabel(" not in whole and "TagText(" not in whole:
                continue
            start = src.rfind("\n", 0, m.start()) + 1
            before = src[max(0, start - 400):m.start()]
            if "for (" not in "\n".join(before.split("\n")[-4:]):
                continue
            h = re.search(r'hint\(\s*"((?:[^"\\]|\\.)*)"\s*\)', whole)
            if h and "$" not in h.group(1):
                bad.append(f"{f}:{src.count(chr(10), 0, m.start()) + 1}: chips in a loop share one note: {h.group(1)[:50]}")
        for m in re.finditer(r"(?<![A-Za-z])Chips\(", src):
            if src[max(0, m.start() - 4):m.start()] == "fun ":
                continue
            args, _ = call_span(src, m.start())
            if "choiceLabel(" in args and "notes" not in args:
                bad.append(f"{f}:{src.count(chr(10), 0, m.start()) + 1}: Chips with pictogram labels and no notes")
    for b in bad:
        print(b)
    print(f"{len(bad)} button(s) without a long-press note in {len(files)} file(s)")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
