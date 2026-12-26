"""Every button that shows only a sign explains itself on a long press (5.8.22): an IconButton, or a TextButton whose
a Button or an OutlinedButton whose content is a sign alone (Text("✕")), needs Modifier.hint("…") in its call. Buttons drawn with BtnLabel get it by
themselves when the words are hidden. Fails the build for one without.
The rule "a sign plus a word" has one agreed exception (5.8.44): the small ✕ inside a row that takes one thing
away or hides it (a file, an image, a calendar, a project file, a hint, a search). They stay a sign with this
long-press hint. A ✕ that stands by itself as a button has a word (BtnLabel) and follows the Labels setting.
Decided for good on 26 Dec 2026 (5.8.114): a sign that explains itself gets no word, only this long-press hint:
ⓘ, ✕, the top bar's signs (menu, back, forward, refresh and those beside them), ★, the signs on a model's card and in
a list's row (rename, delete, statistics, load, unload), ＋ and the microphone at the message box, 🔎 in a field.
Not to be raised again as "sign-only buttons without a word".
"""
import pathlib
import re
import sys


def call_span(src, start):
    """From the '(' after start to its matching ')', then the following {...} content block if any."""
    i = src.index("(", start)
    depth = 0
    j = i
    while j < len(src):
        ch = src[j]
        if ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
            if depth == 0:
                break
        j += 1
    args = src[i:j + 1]
    k = j + 1
    while k < len(src) and src[k] in " \t":
        k += 1
    body = ""
    if k < len(src) and src[k] == "{":
        d = 0
        m = k
        while m < len(src):
            if src[m] == "{":
                d += 1
            elif src[m] == "}":
                d -= 1
                if d == 0:
                    break
            m += 1
        body = src[k:m + 1]
    return args, body


# The arguments may hold calls of their own (modifier = X(…)): one level of nested parentheses is matched.
ARGS = r'(?:[^()]|\([^()]*\))*\)'
SIGN = r'("[^"A-Za-z0-9]{1,4}"|SIGN_\w+|sign\("[^"]+"\))'
# A sign alone, or one of two signs (if (…) "🔒" else "🔓"); a sign followed by "+ words" isn't sign-only.
SIGN_ONLY = re.compile(r'^\{\s*((Sign)?Text\((' + SIGN + r'|if \([^()]*\) ' + SIGN + r' else ' + SIGN + r')\s*(,' + ARGS + r'|\))|Icon\(' + ARGS + r')\s*\}$', re.S)
# Buttons whose content decides: sign alone needs a hint (5.8.22: Button and OutlinedButton weren't checked).
CONTENT = {"TextButton", "Button", "OutlinedButton"}


def main():
    bad = []
    for f in sorted(pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "app/src/main").rglob("*.kt")):
        src = f.read_text(encoding="utf-8")
        for m in re.finditer(r"\b(IconButton|TextButton|Button|OutlinedButton|FloatingActionButton|SmallFloatingActionButton|FilledIconButton|OutlinedIconButton)\(", src):
            # Not a definition or an import.
            before = src[max(0, m.start() - 12):m.start()]
            if "fun " in before or "import" in src[src.rfind("\n", 0, m.start()):m.start()]:
                continue
            args, body = call_span(src, m.start())
            if "hint(" in args:
                continue
            if m.group(1) not in CONTENT or SIGN_ONLY.match(body.strip()):
                line = src.count("\n", 0, m.start()) + 1
                bad.append(f"{f}:{line}: {m.group(1)} {body.strip()[:60]}")
    for b in bad:
        print(b)
    print(f"{len(bad)} sign-only button(s) without a long-press hint (Modifier.hint)")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
