"""Import immutable release inputs or check every file against the committed inventory."""
import hashlib, json, subprocess, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TAG = "v3.2.0"
APPLE = "3dcc2abaeab68d03707f241398526d4e6caf784c"
# The web, the reference client: its words contract and the pitch server's conformance fixtures.
WEB = "df50e06c4fcfe82267a88f86e416a9e3cbb1f1a8"
ENGINE = "engine/src/main/assets/Engine"
GOLDEN = "engine/src/androidTest/assets"
CPP = "engine/src/main/cpp"
ART = "renderer/src/main/assets"
APP = "app/src/main"
WEB_TESTS = "pitch/src/androidUnitTest/resources"

def read(repo, *args):
    return subprocess.check_output(["git", "-C", ROOT.parent/repo, *args])

def install(repo, ref, src, dest, keep=lambda name: True):
    for line in read(repo, "ls-tree", "-r", ref, "--", src).decode().splitlines():
        meta, name = line.split("\t")
        if not keep(name):
            continue
        path = ROOT/dest/name[len(src):].lstrip("/") if name != src else ROOT/dest
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(read(repo, "cat-file", "blob", meta.split()[-1]))

def sync():
    for src in ("core", "session", "pitch", "tune", "version.lua", "engine.json", "LICENSE"):
        install("kubb-engine",TAG,src,f"{ENGINE}/{src}")
    for file in ("drive.lua","hashes.json"):
        install("kubb-engine",TAG,"tests/golden/"+file,GOLDEN+"/"+file)
    def apple(src, dst, *args):
        install("throwingwood-apple",APPLE,src,dst,*args)
    kit="ThrowingWoodKit/Sources/"
    for lib in ("CLua","CMusl"):
        apple(kit+lib,CPP+"/"+lib)
    apple("ThrowingWoodKit/Tests/KubbEngineTests/Fixtures/math-probe.json",GOLDEN+"/math-probe.json")
    apple("ThrowingWoodKit/Tests/KubbEngineTests/Fixtures/probe.lua",GOLDEN+"/probe.lua")
    for folder in ("Opening.png","Sounds","Art"):
        apple(kit+"KubbRenderer/"+folder,ART+"/"+folder,lambda n: "/Art/" not in n or n.endswith(("-256.png",".json")))
    fonts="ThrowingWood/Fonts/"
    for file, name in (("Inter.ttf","inter.ttf"),("LondrinaSolid-Black.ttf","londrina.ttf")):
        apple(fonts+file, APP+"/res/font/"+name)
    for name in ("OFL-Inter.txt","OFL-LondrinaSolid.txt"):
        apple(fonts+name, ART+"/"+name)
    apple("ThrowingWood/Assets.xcassets/AppIcon.appiconset/AppIcon.png",APP+"/res/drawable-nodpi/king.png")
    apple("LICENSE",ART+"/LICENSE-ios")
    install("throwingwood-web",WEB,"contract/words.json",WEB_TESTS+"/words.json")
    install("throwingwood-web",WEB,"backend/pitch-server/conformance",WEB_TESTS+"/conformance")

def inventory():
    files={}
    for name in [ENGINE, GOLDEN, CPP+"/CLua", CPP+"/CMusl", ART, APP+"/res/font", APP+"/res/drawable-nodpi", WEB_TESTS]:
        for path in (ROOT/name).rglob("*"):
            if path.is_file():
                files[str(path.relative_to(ROOT))]=hashlib.sha256(path.read_bytes()).hexdigest()
    return dict(engine=TAG, apple=APPLE, web=WEB, files=files)

lock=ROOT/"scripts/vendor.json"
if sys.argv[1:]==["sync"]:
    sync()
    lock.write_text(json.dumps(inventory(),indent=2,sort_keys=True)+"\n")
elif sys.argv[1:]!=["check"]:
    sys.exit("vendor.py sync|check")
if inventory()!=json.loads(lock.read_text()):
    sys.exit("Vendor drift")
manifest=json.loads((ROOT/ENGINE/"engine.json").read_bytes())
assert "v"+manifest["version"]==TAG
assert manifest["files"]=={str(p.relative_to(ROOT/ENGINE)):hashlib.sha256(p.read_bytes()).hexdigest() for p in (ROOT/ENGINE).rglob("*.lua")}
print(TAG,len(manifest["files"]),"engine modules verified")
