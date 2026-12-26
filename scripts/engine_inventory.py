"""Compare packaged resources against every engine entry in scripts/vendor.json."""
from hashlib import sha256
from io import BytesIO
import json
from pathlib import Path
import sys
import tarfile
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
ASSETS = "engine/src/main/assets/"


def inventory(archive, prefix, vendor):
    expected = {key[len(ASSETS):]: value for key, value in vendor["files"].items()
                if key.startswith((ASSETS+"Engine/", ASSETS+"Engines/"))}
    tags = [vendor["engine"], *vendor.get("older", [])]
    if vendor.get("development"):
        tags.append(vendor["development"])
    folders = ["Engine", *("Engines/"+tag[1:].rsplit(".", 1)[0] for tag in tags[1:])]
    actual = {}
    with ZipFile(archive) as package:
        for entry in package.infolist():
            if entry.is_dir() or not entry.filename.startswith((prefix+"Engine/", prefix+"Engines/")):
                continue
            key = entry.filename[len(prefix):]
            if key in actual:
                raise ValueError("duplicate engine file " + key)
            actual[key] = sha256(package.read(entry)).hexdigest()
    errors = sorted(k for k in expected.keys() | actual.keys() if expected.get(k) != actual.get(k))
    if errors:
        raise ValueError("engine package mismatch: " + ", ".join(errors[:6]))
    result = []
    for tag, folder in zip(tags, folders):
        manifest = folder + "/engine.json"
        if manifest not in actual:
            raise ValueError("missing " + manifest)
        result.append(dict(tag=tag, manifest=actual[manifest]))
    return result


def inspect(path):
    vendor = json.loads((ROOT/"scripts/vendor.json").read_text())
    if path.name.endswith(".tar.gz"):
        with tarfile.open(path, "r:gz") as depot:
            jars = [m for m in depot if m.isfile() and m.name.endswith("/engine-desktop.jar")]
            if len(jars) != 1:
                raise ValueError("expected one engine-desktop.jar")
            return inventory(BytesIO(depot.extractfile(jars[0]).read()), "", vendor)
    prefix = {".jar": "", ".apk": "assets/", ".aab": "base/assets/"}[path.suffix]
    return inventory(path, prefix, vendor)


if __name__ == "__main__":
    print(json.dumps(inspect(Path(sys.argv[1]))))
