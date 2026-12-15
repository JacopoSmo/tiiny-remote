#!/usr/bin/env python3
"""One ✕ per window (5.8.44): a dialog whose bottom row has a button with the ✕ sign (Cancel, Not now…)
has no ✕ in its title as well. Everywhere else the title's ✕ (ClosableTitle) is the way to close.
Usage: two_closes.py <source dir> [--fix]"""
import glob, os, re, sys

def blocks(s):
    for m in re.finditer(r'ScaledAlertDialog\(', s):
        i = m.end(); d = 1; j = i
        while d and j < len(s):
            c = s[j]
            d += (c == '(') - (c == ')')
            j += 1
        yield m.start(), i, j

def unwrap(blk):
    """ClosableTitle(x) { inner } -> inner"""
    m = re.search(r'ClosableTitle\(', blk)
    if not m:
        return blk
    i = m.end(); d = 1
    while d:
        d += (blk[i] == '(') - (blk[i] == ')'); i += 1
    k = blk.index('{', i); j = k + 1; d = 1
    while d:
        d += (blk[j] == '{') - (blk[j] == '}'); j += 1
    return blk[:m.start()] + blk[k + 1:j - 1].strip() + blk[j:]

def main():
    root = sys.argv[1]; fix = '--fix' in sys.argv; bad = 0
    for f in sorted(glob.glob(os.path.join(root, '**', '*.kt'), recursive=True)):
        s = open(f, encoding='utf-8').read(); out = s; shift = 0
        for a, i, j in blocks(s):
            blk = s[i:j]
            if 'ClosableTitle' in blk and re.search(r'symbol = "✕"', blk):
                bad += 1
                print(f"{f}:{s.count(chr(10), 0, a) + 1}: a ✕ in the title and a ✕ button below: take the title's out")
                if fix:
                    new = unwrap(blk)
                    out = out[:i + shift] + new + out[j + shift:]
                    shift += len(new) - len(blk)
        if fix and out != s:
            open(f, 'w', encoding='utf-8').write(out)
    print(f"{bad} window(s) with two ✕")
    return 1 if bad and not fix else 0

sys.exit(main())
