#!/usr/bin/env python3
"""Rows of buttons on pages and cards (5.8.112): the same rule as in the dialogs.

Every FlowRow, and every short Row, that holds two or more buttons with written words has them A–Z, and a button that leaves everything as
it is (symbol = "✕": Cancel, Done, Hide, No, Not now) comes after all others. Buttons inside a dialog that is opened
from within the row are the dialog's (dialogs.py checks those). A row whose order is meant otherwise says so in a
comment with the words "row order:" and the reason.

Usage: button_rows.py <source dir>"""
import glob, os, re, sys
sys.path.insert(0, os.path.dirname(__file__))
from dialogs import block, buttons


def rows(root):
    for f in sorted(glob.glob(os.path.join(root, '**', '*.kt'), recursive=True)):
        s = open(f, encoding='utf-8').read()
        for m in re.finditer(r'(?<![A-Za-z])(?:FlowRow|Row|StartRow)\b\s*(\()?', s):
            i = m.end()
            if m.group(1):
                i = block(s, i)
            b = re.match(r'\s*\{', s[i:])
            if not b:
                continue
            start = i + b.end()
            body = s[start:block(s, start, '{', '}') - 1]
            # A Row is a row of buttons only when it is short; a longer one is a card or a line with more in it.
            if 'FlowRow' not in m.group(0) and len(body) > 1600:
                continue
            yield f, s.count('\n', 0, m.start()) + 1, body


def without_dialogs(body):
    out, at = [], 0
    for m in re.finditer(r'\b(ScaledAlertDialog|StopAsk|TerminalGuide|DropdownMenu|ScaledDropdownMenu)\(', body):
        if m.start() < at:
            continue
        out.append(body[at:m.start()])
        at = block(body, m.end())
    return ''.join(out) + body[at:]


def main(root):
    bad = n = 0
    for f, line, body in rows(root):
        if 'row order:' in body:
            continue
        b = buttons(without_dialogs(body))
        if len(b) < 2:
            continue
        n += 1
        plain = [w.lower() for w, x in b if not x]
        closes = [k for k, (w, x) in enumerate(b) if x]
        if plain != sorted(plain) or (closes and closes[0] < len(b) - len(closes)):
            bad += 1
            print(f'{os.path.relpath(f, root)}:{line}: ' + ', '.join(w + (' ✕' if x else '') for w, x in b))
    print(f'{bad} row(s) of buttons out of order, of {n}')
    return 1 if bad else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1]))
