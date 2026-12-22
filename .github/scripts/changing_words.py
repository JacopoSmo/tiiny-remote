"""A button with a sign whose word carries something that changes (a number, a name, a time: "Update all (2)",
"Stop (0:12)", or one put together with count(…)) shows it with Labels on "Pictograms only" too (5.8.61): BtnLabel(…, tag = …), the short text that stays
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
            # The word: the first argument whole (5.8.88). It was only looked at when it began with a text holding "$",
            # so a word put together with count(…) ("Temperature test: " + count(n, "model")) went by unseen.
            first, depth, quote, i = "", 0, False, 1
            while i < len(args):
                ch = args[i]
                if quote:
                    if ch == "\\":
                        first += args[i:i + 2]
                        i += 2
                        continue
                    quote = ch != '"'
                elif ch == '"':
                    quote = True
                elif ch in "([{":
                    depth += 1
                elif ch in ")]}":
                    if depth == 0:
                        break
                    depth -= 1
                elif ch == "," and depth == 0:
                    break
                first += ch
                i += 1
            if "$" not in first.replace("\\$", "") and "count(" not in first:
                continue
            word = re.search(r'"((?:[^"\\]|\\.)*)"', first)
            if not word:
                continue
            rest = args[i:]
            sign = "symbol =" in rest or "icon =" in rest or re.match(r"\s*,\s*[A-Za-z_.]*(Icons?\b|Icon\b)", rest)
            if not sign or "tag =" in rest or "/* shown beside" in args:
                continue
            bad.append(f"{f}:{src.count(chr(10), 0, m.start()) + 1}: {word.group(1)[:70]}")
    # Create's run buttons get their word from the caller ("Generate  ·  about 3 min"): the changing part must reach
    # the label as its tag (5.8.90: with pictograms only the time was dropped with the word).
    panel = root / "java/app/tiinyremote/CreateCommon.kt"
    if panel.exists() and "tag = runTag(label)" not in panel.read_text(encoding="utf-8"):
        bad.append(f"{panel}: RunPanel's button must carry tag = runTag(label)")
    for b in bad:
        print(b)
    print(f"{len(bad)} button(s) whose changing word is lost with pictograms only (add tag = …)")
    sys.exit(1 if bad else 0)


main()
