"""The checks scripts/check-aab runs on a Play bundle before it is uploaded."""
import json
from pathlib import Path
import re
import struct
from xml.etree import ElementTree
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = "com.throwingwood.app"
ABIS = ("arm64-v8a", "x86_64")
ANDROID = "{http://schemas.android.com/apk/res/android}"
PAGE = 16384
# Google Play's floor for an update's target API level (August 2025 onward).
PLAY_TARGET_FLOOR = 35


def allowlist():
    lines = (ROOT / "scripts/permissions.txt").read_text().splitlines()
    return {line.strip() for line in lines if line.strip() and not line.startswith("#")}


def gradle():
    app = (ROOT / "app/build.gradle.kts").read_text()
    return dict(versionCode=int(re.search(r"versionCode = (\d+)", app)[1]),
                targetSdk=int(re.search(r"targetSdk = (\d+)", app)[1]))


def proto_apk(bundle, out):
    """aapt2 reads a proto APK, not a bundle: the base module's manifest and resources
    at the root of a zip are one."""
    with ZipFile(bundle) as source, ZipFile(out, "w") as target:
        target.writestr("AndroidManifest.xml", source.read("base/manifest/AndroidManifest.xml"))
        target.writestr("resources.pb", source.read("base/resources.pb"))


ELEMENT = re.compile(r"^( *)E: (\S+)")
ATTRIBUTE = re.compile(r'^( *)A: (?:http://schemas\.android\.com/apk/res/android:)?([A-Za-z]+)(?:\(0x[0-9a-f]+\))?=(.*)$')


def parse_xmltree(text):
    """The element tree `aapt2 dump xmltree` prints, android: attributes under ANDROID."""
    root, stack = None, []
    for line in text.splitlines():
        if m := ELEMENT.match(line):
            depth = len(m[1])
            while stack and stack[-1][0] >= depth:
                stack.pop()
            node = ElementTree.Element(m[2]) if not stack else ElementTree.SubElement(stack[-1][1], m[2])
            root = root if root is not None else node
            stack.append((depth, node))
        elif (m := ATTRIBUTE.match(line)) and stack:
            android = "schemas.android.com" in line.split("=", 1)[0]
            value = m[3]
            raw = re.search(r'\(Raw: "(.*)"\)$', value)
            if raw:
                value = raw[1]
            elif b := re.fullmatch(r"\(type 0x12\)0x([0-9a-f]+)", value):
                value = "true" if int(b[1], 16) else "false"
            stack[-1][1].set((ANDROID if android else "") + m[2], value)
    if root is None:
        raise ValueError("no manifest in the aapt2 output")
    return root


def manifest_errors(root, last_code, expected, allowed):
    """`root` is the bundle's manifest (parse_xmltree); `last_code` the last Play
    receipt's versionCode (None for the first upload)."""
    errors = []
    if root.get("package") != PACKAGE:
        errors.append("package is %s, not %s" % (root.get("package"), PACKAGE))
    code = int(root.get(ANDROID + "versionCode") or 0)
    if code != expected["versionCode"]:
        errors.append("versionCode %d disagrees with app/build.gradle.kts (%d)" % (code, expected["versionCode"]))
    if last_code is not None and code <= last_code:
        errors.append("versionCode %d is not above the last receipt's %d" % (code, last_code))
    sdk = root.find("uses-sdk")
    target = int(sdk.get(ANDROID + "targetSdkVersion") or 0) if sdk is not None else 0
    if target != expected["targetSdk"]:
        errors.append("targetSdk %d disagrees with app/build.gradle.kts (%d)" % (target, expected["targetSdk"]))
    if target < PLAY_TARGET_FLOOR:
        errors.append("targetSdk %d is below Play's floor %d" % (target, PLAY_TARGET_FLOOR))
    asked = {p.get(ANDROID + "name") for tag in ("uses-permission", "uses-permission-sdk-23")
             for p in root.findall(tag)}
    for name in sorted(asked - allowed):
        errors.append("permission not on scripts/permissions.txt: " + name)
    app = root.find("application")
    for flag in ("debuggable", "testOnly", "usesCleartextTraffic"):
        if app is not None and app.get(ANDROID + flag) == "true":
            errors.append("unsafe manifest flag " + flag)
    return errors


def load_alignments(elf):
    """The p_align of every PT_LOAD segment of a 64-bit little-endian ELF file."""
    if elf[:4] != b"\x7fELF" or elf[4] != 2 or elf[5] != 1:
        raise ValueError("not a 64-bit little-endian ELF file")
    phoff, = struct.unpack_from("<Q", elf, 0x20)
    size, count = struct.unpack_from("<HH", elf, 0x36)
    result = []
    for i in range(count):
        kind, = struct.unpack_from("<I", elf, phoff + i*size)
        if kind == 1:
            result.append(struct.unpack_from("<Q", elf, phoff + i*size + 0x30)[0])
    return result


def library_errors(bundle):
    errors = []
    with ZipFile(bundle) as z:
        names = set(z.namelist())
        for abi in ABIS:
            if "base/lib/%s/libkubb.so" % abi not in names:
                errors.append("missing the game engine for " + abi)
        for name in sorted(n for n in names if n.startswith("base/lib/") and n.endswith(".so")):
            aligns = load_alignments(z.read(name))
            if not aligns or min(aligns) < PAGE:
                errors.append("%s is not 16 KB aligned (%s)" % (name, aligns))
        abis = {n.split("/")[2] for n in names if n.startswith("base/lib/") and n.count("/") >= 3}
        for extra in sorted(abis - set(ABIS)):
            errors.append("unexpected ABI " + extra)
    return errors


def last_code(path):
    receipt = json.loads(Path(path).read_text())
    if receipt.get("channel") != "play" or not isinstance(receipt.get("versionCode"), int):
        raise ValueError("not a Play receipt with a versionCode: " + str(path))
    return receipt["versionCode"]
