"""A button with a sign whose word carries something that changes (a number, a name, a time: "Update all (2)",
"Stop (0:12)") shows it with Labels on "Pictograms only" too (5.8.61): BtnLabel(…, tag = …), the short text that stays
beside the sign. Where the same is already said right beside the button, the call carries /* shown beside: … */ instead.
Fails the build for a BtnLabel with a sign, a "$" in its word and neither."""
import pathlib
import re
import sys

sys.path.insert(0, str(pathlib.Path(__file__).parent))
from sign_hints import call_span  # noqa: E402


def main():
    root = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "app/src/main")
    bad = []
    for f in sorted(root.rglob("*.kt")):
        src = f.read_text(encoding="utf-8")
        for m in re.finditer(r"\bBtnLabel\(", src):
            if src[max(0, m.start() - 4):m.start()] == "fun ":
                continue
            args, _ = call_span(src, m.start())
            word = re.match(r'\(\s*(?:/\*.*?\*/\s*)?"((?:[^"\\]|\\.)*)"', args, re.S)
            if not word or "$" not in word.group(1).replace("\\$", ""):
                continue
            rest = args[word.end():]
            sign = "symbol =" in rest or "icon =" in rest or re.match(r"\s*,\s*[A-Za-z_.]*(Icons?\b|Icon\b)", rest)
            if not sign or "tag =" in rest or "/* shown beside" in args:
                continue
            bad.append(f"{f}:{src.count(chr(10), 0, m.start()) + 1}: {word.group(1)[:70]}")
    for b in bad:
        print(b)
    print(f"{len(bad)} button(s) whose changing word is lost with pictograms only (add tag = …)")
    sys.exit(1 if bad else 0)


main()
