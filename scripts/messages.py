"""Build the Android and desktop string catalog from the web's contract/words.json, and
About's credits from the contract/about.json beside it."""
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


def generate_about(languages):
    """About's blocks in every language: a kind and its parts, a part with an href a link."""
    kinds = [b["kind"] for b in languages["en"]]
    links = [[p.get("href") for p in b["parts"] if "href" in p] for b in languages["en"]]
    lines = ["// Generated from contract/about.json by scripts/messages.py.",
             "package com.throwingwood.app", "",
             "val aboutCredits:Map<String,List<Credit>> by lazy { mapOf("]
    for tag in ("en", *LANGUAGES):
        blocks = languages[tag]
        if [b["kind"] for b in blocks] != kinds or [[p["href"] for p in b["parts"] if "href" in p] for b in blocks] != links:
            raise ValueError(f"About differs in {tag}")
        lines.append(f"    {quote(tag)} to listOf(")
        for block in blocks:
            parts = ", ".join(f"CreditPart({', '.join(quote(p[k]) for k in ('text', 'href') if k in p)})" for p in block["parts"])
            lines.append(f"        Credit(CreditKind.{block['kind'].upper()}, {parts}),")
        lines.append("    ),")
    return "\n".join(lines + [") }", ""])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("words", type=Path)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    words = json.loads(args.words.read_text(encoding="utf-8"))
    files = {OUT: generate(words["messages"]),
             OUT.with_name("WebPhrases.kt"): generate_phrases(words["phrases"])}
    about = args.words.with_name("about.json")
    if about.exists():
        files[OUT.with_name("AboutCredits.kt")] = generate_about(json.loads(about.read_text(encoding="utf-8"))["languages"])
    for path, content in files.items():
        if args.check:
            if content != path.read_text(encoding="utf-8"):
                raise SystemExit(f"{path.name} differs from the supplied contract.")
        else:
            path.write_text(content, encoding="utf-8")
