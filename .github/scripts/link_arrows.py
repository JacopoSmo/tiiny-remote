#!/usr/bin/env python3
"""A button that leads to another page of the app shows the link mark "→" in front (5.8.78): BtnLabel(…, link = true),
or SIGN_LINK in a plain label. Checked where the button itself asks for the page (Nav.request.value = … in its
onClick, on the button's own line). Fails the build for one without the mark.
Usage: link_arrows.py <source dir>"""
import glob, os, re, sys

bad = []
for f in sorted(glob.glob(os.path.join(sys.argv[1], '**', '*.kt'), recursive=True)):
    for n, line in enumerate(open(f, encoding='utf-8').read().splitlines(), 1):
        if 'Nav.request.value = ' not in line or 'Button(' not in line:
            continue
        if 'BtnLabel(' in line and 'link = true' not in line:
            bad.append(f"{os.path.basename(f)}:{n}: BtnLabel without link = true")
        elif 'BtnLabel(' not in line and ('Text(' in line) and 'SIGN_LINK' not in line and '→' not in line:
            bad.append(f"{os.path.basename(f)}:{n}: a label without SIGN_LINK")
for b in bad:
    print(b)
print(f"{len(bad)} link button(s) without the → mark")
sys.exit(1 if bad else 0)
