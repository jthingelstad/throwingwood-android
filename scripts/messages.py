"""Build the Android and desktop string catalog from the web's contract/words.json."""
import argparse
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "ui/src/shared/kotlin/com/throwingwood/app/MessageCatalog.kt"
LANGUAGES = ("sv", "de", "es", "da", "fr", "nl")


def checked(key, language, source, value):
    slot = r"\{[a-zA-Z0-9]+\}"
    if not value.strip() or sorted(re.findall(slot, source)) != sorted(re.findall(slot, value)):
        raise ValueError(f"Invalid {language} translation for {key!r}")
    return value


def quote(text):
    return json.dumps(text, ensure_ascii=False).replace("$", r"\$")


def generate(messages):
    lines = ["// Generated from contract/words.json by scripts/messages.py.",
             "package com.throwingwood.app", "", "internal val messageCatalog=mapOf("]
    for key, row in sorted(messages.items()):
        locales = row["locales"]
        assert "other" in locales["en"], key
        for tag in LANGUAGES:
            for form, source in locales["en"].items():
                checked(key, tag, source, locales[tag][form])
        lines.append(f'    {quote(key)} to mapOf(')
        for tag, forms in sorted(locales.items()):
            entries = ", ".join(f"{quote(k)} to {quote(v)}" for k, v in sorted(forms.items()))
            lines.append(f'        {quote(tag)} to mapOf({entries}),')
        lines.append("    ),")
    return "\n".join(lines + [")", ""])


def generate_phrases(rows):
    # Small functions keep the shared dictionary below the JVM method limit.
    lines = ["// Generated from contract/words.json by scripts/messages.py.",
             "package com.throwingwood.app", "", "internal fun webPhrases()=buildMap<String,Translation> {"]
    keys = sorted(rows)
    chunks = []
    for i in range(0, len(keys), 80):
        fn = f"webPart{i // 80}"
        lines.append(f"    {fn}()")
        chunks += ["", f"private fun MutableMap<String,Translation>.{fn}() {{"]
        for key in keys[i:i+80]:
            values = (checked(key, tag, key, rows[key][tag]) for tag in LANGUAGES)
            chunks.append(f"    this[{quote(key)}]=Translation({','.join(map(quote, values))})")
        chunks.append("}")
    return "\n".join(lines + ["}"] + chunks + [""])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("words", type=Path)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    words = json.loads(args.words.read_text(encoding="utf-8"))
    files = {OUT: generate(words["messages"]),
             OUT.with_name("WebPhrases.kt"): generate_phrases(words["phrases"])}
    for path, content in files.items():
        if args.check:
            if content != path.read_text(encoding="utf-8"):
                raise SystemExit(f"{path.name} differs from the supplied contract.")
        else:
            path.write_text(content, encoding="utf-8")
