"""Build the Android and desktop string catalog from the web's contract/words.json."""
import argparse
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "ui/src/shared/kotlin/com/throwingwood/app/MessageCatalog.kt"


def quote(text):
    return json.dumps(text, ensure_ascii=False).replace("$", r"\$")


def generate(messages):
    lines = ["// Generated from contract/words.json by scripts/messages.py.",
             "package com.throwingwood.app", "", "internal val messageCatalog=mapOf("]
    for key, row in sorted(messages.items()):
        locales = row["locales"]
        assert "other" in locales["en"], key
        lines.append(f'    {quote(key)} to mapOf(')
        for tag, forms in sorted(locales.items()):
            entries = ", ".join(f"{quote(k)} to {quote(v)}" for k, v in sorted(forms.items()))
            lines.append(f'        {quote(tag)} to mapOf({entries}),')
        lines.append("    ),")
    return "\n".join(lines + [")", ""])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("words", type=Path)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    content = generate(json.loads(args.words.read_text(encoding="utf-8"))["messages"])
    if args.check:
        if content != OUT.read_text(encoding="utf-8"):
            raise SystemExit("String catalog differs from the supplied contract.")
    else:
        OUT.write_text(content, encoding="utf-8")
