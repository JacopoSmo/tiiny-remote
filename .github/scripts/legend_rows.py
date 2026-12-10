"""The pictogram legend (Settings → What the pictograms mean): one sign per row, each sign once (5.8.22: rows holding
several signs, or a word, broke into a tall column on narrow phones). Fails the build otherwise."""
import pathlib
import re
import sys

src = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "app/src/main/java/app/tiinyremote/SettingsScreen.kt").read_text(encoding="utf-8")
start = src.index("val signs = listOf")
end = src.index("ScaledAlertDialog(", start)
keys = re.findall(r'^\s*"([^"]+)" to "', src[start:end], re.M)
# Material and own icons too (5.8.22): checked for twice only.
icons = re.findall(r'^\s*((?:Icons\.[\w.]+)|\w+Icon) to "', src[start:end], re.M)
bad = [k for k in keys if " " in k.strip() or re.search(r"[A-Za-z]", k)]
dups = sorted({k for k in keys if keys.count(k) > 1} | {k for k in icons if icons.count(k) > 1})
for k in bad:
    print(f"more than one sign, or a word: {k!r}")
for k in dups:
    print(f"twice: {k!r}")
print(f"{len(keys)} legend rows; {len(bad)} with more than one sign, {len(dups)} twice")
sys.exit(1 if bad or dups else 0)
