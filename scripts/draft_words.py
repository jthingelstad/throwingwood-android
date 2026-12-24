"""The languages that are written but not offered yet: Danish, French and Dutch.

scripts/drafts/<code>.json has the words only the Android and Steam apps say ("phrases", the
keys of NativePhrases.kt and ChipRows.kt) and the language's own name ("name"). All other
words are the web's, src/languages/<code>.json there. No build a player gets has any of it.

  draft_words.py              what each draft lacks of these apps' own words. It warns (on
                              the pull request, in CI) and never fails: a language no player
                              can choose holds nobody's change up
  draft_words.py WEB          the same, and what it lacks of the web's words
  draft_words.py WEB --write  write ui/build/drafts, which a build made with
                              -PdraftLanguages carries, to look at a draft on a screen
"""
import argparse
import json
import os
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / "ui/src/shared/kotlin/com/throwingwood/app"
DRAFTS = ROOT / "scripts/drafts"
OUT = ROOT / "ui/build/drafts/drafts"
STRING = r'("(?:[^"\\]|\\.)*")'


def native():
    """The keys of the Translation rows these apps write by hand."""
    keys = []
    for name in ("NativePhrases.kt", "ChipRows.kt"):
        text = (APP / name).read_text(encoding="utf-8")
        found = re.findall(r"(?:this\[)?" + STRING + r"\]?\s*(?:=|to)\s*Translation\(", text)
        keys += [json.loads(key.replace(r"\$", "$")) for key in found]
        if len(found) != text.count("Translation("):
            raise ValueError(f"{name}: a Translation row this script cannot read")
    return keys


def wrong(source, text):
    """Why this is no translation of the line, or None."""
    if not text:
        return "missing"
    if sorted(re.findall(r"\{\w+\}", source)) != sorted(re.findall(r"\{\w+\}", text)):
        return "its {} slots are not the English ones"
    if re.findall(r"^\s*|\s*$", source) != re.findall(r"^\s*|\s*$", text):
        return "the space at its start or end is not the English's"
    return None


def draft(path):
    return json.loads(path.read_text(encoding="utf-8"))


def problems(path):
    own, keys = draft(path)["phrases"], native()
    found = [f"{key!r}: {why}" for key in keys if (why := wrong(key, own.get(key)))]
    return found + [f"{key!r}: not a line of NativePhrases.kt or ChipRows.kt" for key in own if key not in keys]


def complete(web, path):
    """Everything the draft says here, and what the web's part of it lacks."""
    own = draft(path)
    said = draft(web / f"src/languages/{path.stem}.json")
    of_web = {**said["extras"], **said["sentences"], **said["phrases"]}
    contract = json.loads((web / "contract/words.json").read_text(encoding="utf-8"))
    found = [f"{key!r}: {why}" for key in contract["phrases"] if (why := wrong(key, of_web.get(key)))]
    found += [f"message {key}: missing" for key in contract["messages"]
              if not re.fullmatch(r"language\.[a-z]{2}", key) and not said["messages"].get(key)]
    words = {key: of_web[key] for key in contract["phrases"] if of_web.get(key)}
    words["earned.Got it"] = of_web.get("earned.Got it", "")
    return {"name": own["name"], "phrases": {**words, **own["phrases"]}, "messages": said["messages"]}, found


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("web", type=Path, nargs="?")
    parser.add_argument("--write", action="store_true")
    args = parser.parse_args()
    if args.write and not args.web:
        parser.error("--write needs the web checkout")
    for path in sorted(DRAFTS.glob("*.json")):
        found = problems(path)
        if args.web:
            words, more = complete(args.web, path)
            found += more
            if args.write:
                OUT.mkdir(parents=True, exist_ok=True)
                (OUT / path.name).write_text(json.dumps(words, ensure_ascii=False), encoding="utf-8")
        said = f"{path.stem}: a hidden draft, {len(found)} lines to bring up to date. This holds nothing up."
        if found and os.environ.get("GITHUB_ACTIONS"):
            said = f"::warning file=scripts/drafts/{path.name},title=Draft language {path.stem}::{said}"
        print(said if found else f"{path.stem}: a hidden draft, up to date")
        for line in found:
            print(f"  {line}")
