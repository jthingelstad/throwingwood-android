"""Import immutable release inputs or check every file against the committed inventory.

The engines this build carries (docs/ENGINES.md), decided here and nowhere else: TAG, the
release every new match plays on, in engine/src/main/assets/Engine/, and OLDER, the older
releases a pitch or a kept match may still need, each in Engines/<major.minor>/ beside it.
Each engine's golden driver and corpus go with it: the newest's in GOLDEN, an older one's in
GOLDEN/older/<major.minor>/. OLDER's major.minors are also written as compiled code
(SUPPORTED), so the app never carries an engine folder this list does not name.

A patch of the newest: change TAG, run sync, then the tests. A new minor: put the old TAG
in OLDER, set TAG, run sync, then the tests.
"""
import hashlib, json, os, re, shutil, subprocess, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
# The checkouts it reads from (kubb-engine, throwingwood-apple, throwingwood-web): beside this
# one, or in THROWINGWOOD_REPOS for a worktree kept elsewhere. Only tagged or pinned commits
# are read, never a working tree.
REPOS = Path(os.environ.get("THROWINGWOOD_REPOS") or ROOT.parent)
TAG = "v4.1.7"
OLDER = ["v3.3.4", "v3.2.2"]
# Test-only web preview: keep just the files that differ from TAG.
REFERENCE = "v4.0.18"
FIXTURE_WEB = "b6161b60c2e7087ae10f663fd38c9f522021fde7"
FIXTURES = ("baseball-hand.json", "baseball-hand-4.1.json", "baseball-place-4.1.json")
TEST_ROOT = "desktop/src/test/resources"
TEST_PATCH = TEST_ROOT+"/reference-engine"
APPLE = "3dcc2abaeab68d03707f241398526d4e6caf784c"
# The web, the reference client: contract/platforms.json and every file it names (its words
# contract, the pitch server's conformance fixtures and its references), all in WEB_TESTS.
WEB = "edfb6bf65d61c8522f359b5b5629850d575c5607"
# About's credits in every language (contract/about.json), which scripts/messages.py writes
# into AboutCredits.kt: at its own commit, since a name there needs no new words.
ABOUT = "ae51aea52bb7ad5e2550b58e3a599056efc6d74e"
# The web's chip pictures (public/art/emotes/chips), each at the sizes a screen draws.
CHIPS = "06cc3bed34366831a5fb0889556ee4bc73d0533a"
# The badge pictures (public/art/badges), at the size the apps pack.
BADGES = "5264f2270856c4bf09523bd1c4f17d95061f66d5"
CHIP_FILES = {"counter.png": "chip.png", "counter-144.png": "chip-144.png", "counter-288.png": "chip-288.png"}
ENGINE = "engine/src/main/assets/Engine"
ENGINES = "engine/src/main/assets/Engines"
GOLDEN = "engine/src/androidTest/assets"
SUPPORTED = "engine/src/shared/kotlin/com/throwingwood/engine/Supported.kt"
# The web's mode pictures and the scenery behind its Home, as it has them. scripts/mode-art.py
# draws from them the ones the apps ship.
MODE_ART = "art/modes"
MODE_SOURCES = {"kubb.svg": "src/ui/look/kubb-mode.svg", "kubb-home.svg": "src/ui/look/kubb-home-background.svg",
                **{f"{m}.svg": f"src/modes/{m}/art.svg" for m in ("baseball", "power", "speed")},
                **{f"{m}-home.svg": f"src/modes/{m}/home-background.svg" for m in ("baseball", "power", "speed")}}
CPP = "engine/src/main/cpp"
ART = "renderer/src/main/assets"
APP = "app/src/main"
WEB_TESTS = "pitch/src/androidUnitTest/resources"
ENGINE_PATHS = ("core", "session", "pitch", "tune", "modes", "version.lua", "engine.json", "LICENSE")
GOLDEN_FILES = ("drive.lua", "hashes.json")

def minor(tag):
    return ".".join(tag.lstrip("v").split(".")[:2])

def number(mm):
    return tuple(int(x) for x in mm.split("."))

def engine_dir(tag):
    return ENGINE if tag == TAG else f"{ENGINES}/{minor(tag)}"

def golden_dir(tag):
    return GOLDEN if tag == TAG else f"{GOLDEN}/older/{minor(tag)}"

def supported():
    names = ", ".join(f'"{minor(tag)}"' for tag in OLDER)
    return ("package com.throwingwood.engine\n\n"
            "// Written by scripts/vendor.py sync from its OLDER (never by hand): the older engines\n"
            "// this build carries beside the newest, by major.minor, newest first (docs/ENGINES.md).\n"
            "object Supported {\n"
            f"    const val NEWEST = \"{minor(TAG)}\"\n"
            f"    val older: List<String> = listOf({names})\n"
            "}\n")

def read(repo, *args):
    return subprocess.check_output(["git", "-C", REPOS/repo, *args])

def install(repo, ref, src, dest, keep=lambda name: True):
    for line in read(repo, "ls-tree", "-r", ref, "--", src).decode().splitlines():
        meta, name = line.split("\t")
        if not keep(name):
            continue
        path = ROOT/dest/name[len(src):].lstrip("/") if name != src else ROOT/dest
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(read(repo, "cat-file", "blob", meta.split()[-1]))

def check_older():
    mms = [minor(tag) for tag in OLDER]
    assert len(set(mms)) == len(mms), f"OLDER names a major.minor twice: {OLDER}"
    for tag in OLDER:
        assert number(minor(tag)) < number(minor(TAG)), f"OLDER {tag} is not older than TAG {TAG}"
    assert mms == sorted(mms, key=number, reverse=True), "OLDER is newest first"

def sync():
    check_older()
    # every engine and corpus written afresh: nothing of a dropped engine stays behind
    for path in (ENGINE, ENGINES, f"{GOLDEN}/older", f"{GOLDEN}/development"):
        shutil.rmtree(ROOT/path, ignore_errors=True)
    for tag in (TAG, *OLDER):
        for src in ENGINE_PATHS:
            install("kubb-engine", tag, src, f"{engine_dir(tag)}/{src}",
                    lambda name: name.endswith(".lua") or name in ("LICENSE", "engine.json"))
        for file in GOLDEN_FILES:
            install("kubb-engine", tag, "tests/golden/"+file, golden_dir(tag)+"/"+file)
    (ROOT/SUPPORTED).write_text(supported())
    shutil.rmtree(ROOT/TEST_PATCH, ignore_errors=True)
    manifest = json.loads(read("kubb-engine", "show", REFERENCE+":engine.json"))
    install("kubb-engine", REFERENCE, "engine.json", TEST_PATCH+"/engine.json")
    for name, digest in manifest["files"].items():
        shared = ROOT/engine_dir(TAG)/name
        if not shared.is_file() or hashlib.sha256(shared.read_bytes()).hexdigest()!=digest:
            install("kubb-engine", REFERENCE, name, TEST_PATCH+"/"+name)
    for name in FIXTURES:
        install("throwingwood-web", FIXTURE_WEB, "tests/fixtures/"+name, TEST_ROOT+"/"+name)
    def apple(src, dst, *args):
        install("throwingwood-apple",APPLE,src,dst,*args)
    kit="ThrowingWoodKit/Sources/"
    for lib in ("CLua","CMusl"):
        apple(kit+lib,CPP+"/"+lib)
    apple("ThrowingWoodKit/Tests/KubbEngineTests/Fixtures/math-probe.json",GOLDEN+"/math-probe.json")
    apple("ThrowingWoodKit/Tests/KubbEngineTests/Fixtures/probe.lua",GOLDEN+"/probe.lua")
    for folder in ("Opening.png","Sounds","Art"):
        apple(kit+"KubbRenderer/"+folder,ART+"/"+folder,lambda n: "/Art/" not in n or n.endswith(("-256.png",".json")))
    # the badges are the web's own: the Apple copy can be older
    install("throwingwood-web",BADGES,"public/art/badges",ART+"/Art/badges",lambda n: n.endswith("-256.png"))
    fonts="ThrowingWood/Fonts/"
    for file, name in (("Inter.ttf","inter.ttf"),("LondrinaSolid-Black.ttf","londrina.ttf")):
        apple(fonts+file, APP+"/res/font/"+name)
    for name in ("OFL-Inter.txt","OFL-LondrinaSolid.txt"):
        apple(fonts+name, ART+"/"+name)
    apple("ThrowingWood/Assets.xcassets/AppIcon.appiconset/AppIcon.png",APP+"/res/drawable-nodpi/king.png")
    apple("LICENSE",ART+"/LICENSE-ios")
    for src, dest in CHIP_FILES.items():
        install("throwingwood-web",CHIPS,"public/art/emotes/chips/"+src,APP+"/assets/"+dest)
    for name, src in MODE_SOURCES.items():
        install("throwingwood-web",WEB,src,MODE_ART+"/"+name)
    shutil.rmtree(ROOT/WEB_TESTS, ignore_errors=True)
    install("throwingwood-web",WEB,"contract/platforms.json",WEB_TESTS+"/platforms.json")
    install("throwingwood-web",WEB,"contract/words.json",WEB_TESTS+"/words.json")
    install("throwingwood-web",ABOUT,"contract/about.json",WEB_TESTS+"/about.json")
    install("throwingwood-web",WEB,"backend/pitch-server/conformance",WEB_TESTS+"/conformance")
    for name in json.loads((ROOT/WEB_TESTS/"platforms.json").read_bytes())["references"]:
        install("throwingwood-web",WEB,name,web_reference(name))

def web_reference(name):
    """Where a file platforms.json's `references` names is installed: by its own name."""
    return f"{WEB_TESTS}/references/{Path(name).name}"

def check_web():
    """Every file platforms.json names is here, byte for byte as it says."""
    platforms=json.loads((ROOT/WEB_TESTS/"platforms.json").read_bytes())
    named={WEB_TESTS+"/words.json": platforms["words"]}
    named.update({f"{WEB_TESTS}/conformance/{n}": h for n,h in platforms["conformance"].items()})
    named.update({web_reference(n): h for n,h in platforms["references"].items()})
    for path,digest in named.items():
        assert (ROOT/path).is_file(), f"{path}: named by platforms.json, not installed (run sync)"
        assert hashlib.sha256((ROOT/path).read_bytes()).hexdigest()==digest, f"{path}: not the bytes platforms.json names"
    print(len(named), "web contract files verified")

def check_art():
    """Every mode picture the apps ship was drawn from the SVG that is here."""
    drawn=json.loads((ROOT/MODE_ART/"drawn.json").read_text())
    for name in MODE_SOURCES:
        digest=hashlib.sha256((ROOT/MODE_ART/name).read_bytes()).hexdigest()
        assert drawn.get(name)==digest, f"{name} changed: run scripts/mode-art.py"
        assert (ROOT/APP/"assets/modes"/(Path(name).stem+".webp")).is_file(), f"no picture of {name}"
    print(len(drawn), "mode pictures verified")

def inventory():
    files={}
    for name in [ENGINE, ENGINES, SUPPORTED, GOLDEN, CPP+"/CLua", CPP+"/CMusl", ART, APP+"/res/font", APP+"/res/drawable-nodpi", WEB_TESTS, TEST_PATCH, *(TEST_ROOT+"/"+f for f in FIXTURES), *(APP+"/assets/"+f for f in CHIP_FILES.values()), *(MODE_ART+"/"+f for f in MODE_SOURCES)]:
        root=ROOT/name
        for path in ([root] if root.is_file() else root.rglob("*")):
            if path.is_file():
                files[str(path.relative_to(ROOT))]=hashlib.sha256(path.read_bytes()).hexdigest()
    return dict(engine=TAG, older=OLDER, reference=REFERENCE, fixture_web=FIXTURE_WEB, apple=APPLE, web=WEB, about=ABOUT, chips=CHIPS, badges=BADGES, files=files)

def check_engine(tag):
    """The engine of `tag` is its release byte for byte: every Lua file as its engine.json
    says, nothing beside them but engine.json and LICENSE, and its golden corpus beside it."""
    root=ROOT/engine_dir(tag)
    manifest=json.loads((root/"engine.json").read_bytes())
    assert "v"+manifest["version"]==tag, f"{engine_dir(tag)}: engine.json is {manifest['version']}, the tag is {tag}"
    lua={str(p.relative_to(root)).replace("\\","/"):hashlib.sha256(p.read_bytes()).hexdigest() for p in root.rglob("*.lua")}
    assert manifest["files"]==lua, f"{engine_dir(tag)}: the Lua files differ from engine.json"
    extra=[str(p.relative_to(root)) for p in root.rglob("*") if p.is_file() and p.suffix!=".lua" and p.name not in ("engine.json","LICENSE")]
    assert not extra, f"{engine_dir(tag)}: not in engine.json: {extra}"
    assert (root/"LICENSE").is_file(), f"{engine_dir(tag)}: no LICENSE"
    for file in GOLDEN_FILES:
        assert (ROOT/golden_dir(tag)/file).is_file(), f"no {golden_dir(tag)}/{file}"
    corpus=json.loads((ROOT/golden_dir(tag)/"hashes.json").read_bytes())
    assert minor(corpus["version"])==minor(tag), f"{golden_dir(tag)}: the corpus is {corpus['version']}'s, the engine {tag}"
    print(minor(tag), tag, len(manifest["files"]), "engine modules verified")

def check():
    check_older()
    if inventory()!=json.loads((ROOT/"scripts/vendor.json").read_text()):
        sys.exit("Vendor drift")
    for tag in (TAG, *OLDER):
        check_engine(tag)
    # Each preview module is an exact copy, possibly shared with the current engine.
    reference=json.loads((ROOT/TEST_PATCH/"engine.json").read_bytes())
    assert "v"+reference["version"]==REFERENCE
    for name, digest in reference["files"].items():
        path=ROOT/TEST_PATCH/name
        if not path.is_file():
            path=ROOT/engine_dir(TAG)/name
        assert hashlib.sha256(path.read_bytes()).hexdigest()==digest, name
    for folder, tags in ((ROOT/ENGINES, OLDER), (ROOT/GOLDEN/"older", OLDER)):
        named={minor(tag) for tag in tags}
        for path in (folder.iterdir() if folder.is_dir() else []):
            assert path.name in named, f"{path.relative_to(ROOT)} is unnamed (run sync)"
    assert (ROOT/SUPPORTED).read_text()==supported(), f"{SUPPORTED} differs from OLDER (run sync)"
    check_web()
    check_art()

lock=ROOT/"scripts/vendor.json"
if sys.argv[1:]==["sync"]:
    sync()
    lock.write_text(json.dumps(inventory(),indent=2,sort_keys=True)+"\n")
    drawn=ROOT/MODE_ART/"drawn.json"
    if not drawn.is_file() or json.loads(drawn.read_text())!={n: hashlib.sha256((ROOT/MODE_ART/n).read_bytes()).hexdigest() for n in MODE_SOURCES}:
        sys.exit("The web's mode pictures changed: run scripts/mode-art.py, then vendor.py check")
elif sys.argv[1:]!=["check"]:
    sys.exit("vendor.py sync|check")
check()
