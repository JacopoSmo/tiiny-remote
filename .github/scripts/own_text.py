"""The app's own Text draws line pictograms (LineIcons.kt); Material's Text, imported or called directly, shows the
phone's colour emoji instead. The same for Icon: the app's own draws the line version, Material's the filled one. Fails the build when another file uses Material's. Left out on purpose: LineIcons.kt
(the app's Text itself), Signs.kt (SignText draws the signs itself) and MainActivity.kt (the screen after a failed
start, kept as plain as possible)."""
import pathlib
import re
import sys

bad = []
for f in sorted(pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "app/src/main").rglob("*.kt")):
    if f.name in ("LineIcons.kt", "Signs.kt", "MainActivity.kt"):
        continue
    for n, line in enumerate(f.read_text(encoding="utf-8").splitlines(), 1):
        # Icon too (5.8.88): Material's own was imported in four files, so their ⓘ stayed filled with Line icons on.
        if re.match(r"\s*import androidx\.compose\.material3\.(Text|Icon|\*)\s*$", line) or "androidx.compose.material3.Text(" in line \
                or "androidx.compose.material3.Icon(" in line:
            bad.append(f"{f}:{n}: {line.strip()}")
for b in bad:
    print(b)
print(f"{len(bad)} use(s) of Material's Text or Icon instead of the app's own (line pictograms)")
sys.exit(1 if bad else 0)
