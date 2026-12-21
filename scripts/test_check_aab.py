import json
from io import BytesIO
from pathlib import Path
import struct
import tempfile
import unittest
from zipfile import ZipFile
from check_aab import ANDROID, PACKAGE, last_code, library_errors, load_alignments, manifest_errors, parse_xmltree

A = "http://schemas.android.com/apk/res/android:"


def dump(package=PACKAGE, code=5, target=36, permissions=("android.permission.INTERNET",), debuggable=False):
    """What `aapt2 dump xmltree` prints for a manifest, cut down."""
    lines = ['N: android=http://schemas.android.com/apk/res/android (line=2)',
             '  E: manifest (line=2)',
             '    A: package="%s" (Raw: "%s")' % (package, package),
             '    A: %sversionCode(0x0101021b)=%d (Raw: "%d")' % (A, code, code),
             '      E: uses-sdk (line=7)',
             '        A: %sminSdkVersion(0x0101020c)=29 (Raw: "29")' % A,
             '        A: %stargetSdkVersion(0x01010270)=%d (Raw: "%d")' % (A, target, target)]
    for p in permissions:
        lines += ['      E: uses-permission (line=11)',
                  '        A: %sname(0x01010003)="%s" (Raw: "%s")' % (A, p, p)]
    lines += ['      E: permission (line=19)',
              '        A: %sname(0x01010003)="x.SIGNATURE" (Raw: "x.SIGNATURE")' % A,
              '      E: application (line=30)']
    if debuggable:
        lines.append('        A: %sdebuggable(0x0101000f)=(type 0x12)0xffffffff' % A)
    lines.append('        A: %sallowBackup(0x01010280)=(type 0x12)0x0' % A)
    return "\n".join(lines)


def elf(align):
    """A 64-bit little-endian ELF header with one PT_LOAD of the given alignment."""
    head = bytearray(64)
    head[:6] = b"\x7fELF\x02\x01"
    struct.pack_into("<Q", head, 0x20, 64)
    struct.pack_into("<HH", head, 0x36, 56, 2)
    note = struct.pack("<II6Q", 4, 0, 0, 0, 0, 0, 0, 4)
    load = struct.pack("<II6Q", 1, 5, 0, 0, 0, 0, 0, align)
    return bytes(head) + note + load


class Manifest(unittest.TestCase):
    expected = dict(versionCode=5, targetSdk=36)
    allowed = {"android.permission.INTERNET"}

    def errors(self, last=4, **kw):
        return manifest_errors(parse_xmltree(dump(**kw)), last, self.expected, self.allowed)

    def test_parses(self):
        root = parse_xmltree(dump(debuggable=True))
        self.assertEqual(root.get("package"), PACKAGE)
        self.assertEqual(root.get(ANDROID + "versionCode"), "5")
        self.assertEqual(root.find("application").get(ANDROID + "debuggable"), "true")
        self.assertEqual(root.find("application").get(ANDROID + "allowBackup"), "false")
        self.assertEqual(len(root.findall("uses-permission")), 1)

    def test_a_good_bundle(self):
        self.assertEqual(self.errors(), [])
        self.assertEqual(self.errors(last=None), [])

    def test_each_problem(self):
        self.assertIn("package", self.errors(package=PACKAGE + ".preview")[0])
        self.assertIn("not above the last receipt's 5", " ".join(self.errors(last=5)))
        self.assertIn("disagrees", self.errors(code=6, last=None)[0])
        self.assertTrue(any("below Play's floor" in e for e in
                            manifest_errors(parse_xmltree(dump(target=34)), 4, dict(versionCode=5, targetSdk=34), self.allowed)))
        self.assertEqual(self.errors(permissions=("android.permission.INTERNET", "android.permission.CAMERA")),
                         ["permission not on scripts/permissions.txt: android.permission.CAMERA"])
        self.assertEqual(self.errors(debuggable=True), ["unsafe manifest flag debuggable"])

    def test_the_allowlist_is_the_shipped_manifest(self):
        from check_aab import allowlist
        listed = allowlist()
        self.assertIn("android.permission.POST_NOTIFICATIONS", listed)
        self.assertNotIn("android.permission.CAMERA", listed)


class Libraries(unittest.TestCase):
    def bundle(self, files):
        archive = BytesIO()
        with ZipFile(archive, "w") as z:
            for name, data in files.items():
                z.writestr(name, data)
        return archive

    def test_alignment(self):
        self.assertEqual(load_alignments(elf(16384)), [16384])
        with self.assertRaises(ValueError):
            load_alignments(b"not elf")
        good = {"base/lib/arm64-v8a/libkubb.so": elf(16384), "base/lib/x86_64/libkubb.so": elf(65536)}
        self.assertEqual(library_errors(self.bundle(good)), [])
        bad = {**good, "base/lib/x86_64/libkubb.so": elf(4096)}
        self.assertIn("not 16 KB aligned", library_errors(self.bundle(bad))[0])
        self.assertEqual(library_errors(self.bundle({"base/lib/arm64-v8a/libkubb.so": elf(16384)})),
                         ["missing the game engine for x86_64"])
        self.assertEqual(library_errors(self.bundle({**good, "base/lib/armeabi-v7a/libkubb.so": elf(16384)})),
                         ["unexpected ABI armeabi-v7a"])


class Receipt(unittest.TestCase):
    def test_last_code(self):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d, "r.json")
            path.write_text(json.dumps(dict(channel="play", versionCode=4)))
            self.assertEqual(last_code(path), 4)
            path.write_text(json.dumps(dict(channel="preview", versionCode=4)))
            with self.assertRaises(ValueError):
                last_code(path)


if __name__ == "__main__":
    unittest.main()
