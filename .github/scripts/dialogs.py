#!/usr/bin/env python3
"""The app's dialogs (ScaledAlertDialog), two rules of 5.8.111:

1. Buttons A–Z, the ✕ button last. A dialog's buttons stand in one row in the order they are written (confirmButton's,
   then dismissButton's). The words written there must be in A–Z order, and a button that leaves everything as it is
   (symbol = "✕") comes after all others. A word handed in from outside can't be read here: such a dialog sorts its
   buttons when it draws them, or shows one of two, and says so in a comment with the words "buttons A–Z:".
2. A text that can scroll. The dialog scrolls its text itself unless told not to (scrollText = false). That is for a
   text that scrolls by itself, holds a list or fills the height; a dialog that says so without any of these would
   have a text that can't scroll, and one that has them without saying so would scroll twice (a crash).

Usage: dialogs.py <source dir>"""
import glob, os, re, sys


def block(s, i, o='(', c=')'):
    d = 1
    while d and i < len(s):
        ch = s[i]
        if ch == '"':
            if s.startswith('"""', i):
                i = s.find('"""', i + 3) + 3
                continue
            i += 1
            while i < len(s) and s[i] != '"':
                if s[i] == '\\':
                    i += 1
                i += 1
            i += 1
            continue
        d += (ch == o) - (ch == c)
        i += 1
    return i


def dialogs(root):
    for f in sorted(glob.glob(os.path.join(root, '**', '*.kt'), recursive=True)):
        s = open(f, encoding='utf-8').read()
        for m in re.finditer(r'(?<!fun )\bScaledAlertDialog\(', s):
            yield f, s.count('\n', 0, m.start()) + 1, s[m.start():block(s, m.end())]


def slot(blk, name):
    m = re.search(r'\b' + name + r' = \{', blk)
    return blk[m.end():block(blk, m.end(), '{', '}') - 1] if m else None


def buttons(body):
    """(word, is the ✕ button) for each button whose word is written there, in order."""
    out = []
    for m in re.finditer(r'\b(BtnLabel|DangerButton)\(', body):
        call = body[m.end():block(body, m.end()) - 1]
        first = re.sub(r'/\*.*?\*/', '', call, flags=re.S).lstrip()
        w = re.match(r'"((?:[^"\\]|\\.)*)"', first)
        if w:
            out.append((w.group(1), 'symbol = "✕"' in call))
    return out


# DiffLines (Code.kt) is a list of its own (a LazyColumn inside), as its callers' dialogs must know.
SELF_SCROLL = re.compile(r'verticalScroll|Lazy|DiffLines\(|fillMaxHeight|fillMaxSize|\.weight\(')


def main():
    bad = n = 0
    for f, line, blk in dialogs(sys.argv[1]):
        n += 1
        # A slot written as anything but "= {" (an if, a variable) can't be read here: not allowed (5.8.112).
        hid = re.search(r'\b(confirmButton|dismissButton) = (?!\{|null\b)', blk)
        if hid:
            bad += 1
            print(f"{f}:{line}: {hid.group(1)} isn't written as a block, so its buttons can't be checked")
        b = buttons(slot(blk, 'confirmButton') or '') + buttons(slot(blk, 'dismissButton') or '')
        if 'buttons A–Z:' not in blk:
            words = [w.lower() for w, x in b if not x]
            if words != sorted(words):
                bad += 1
                print(f"{f}:{line}: buttons not in A–Z order: {', '.join(w for w, x in b if not x)}")
            xs = [x for _, x in b]
            if any(xs[i] and not xs[i + 1] for i in range(len(xs) - 1)):
                bad += 1
                print(f"{f}:{line}: the ✕ button isn't last: {', '.join(w for w, _ in b)}")
        text = slot(blk, 'text')
        own = bool(text and SELF_SCROLL.search(text))
        off = 'scrollText = false' in blk
        if own and not off:
            bad += 1
            print(f"{f}:{line}: the text scrolls by itself or holds a list: add scrollText = false")
        if off and not own:
            bad += 1
            print(f"{f}:{line}: scrollText = false, but nothing in the text scrolls: take it out")
    print(f"{bad} dialog(s) out of order or with a text that can't scroll, of {n}")
    sys.exit(1 if bad else 0)


if __name__ == '__main__':
    main()
