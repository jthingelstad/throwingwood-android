from hashlib import sha256
from io import BytesIO
import unittest
from zipfile import ZipFile
from engine_inventory import ASSETS, inventory


class PackagedEngines(unittest.TestCase):
    def test_retained_files(self):
        files = {"Engine/engine.json": b"new", "Engines/3.2/engine.json": b"old",
                 "Engines/3.2/core/a.lua": b"source"}
        vendor = dict(engine="v3.3.0", older=["v3.2.1"],
                      files={ASSETS+k: sha256(v).hexdigest() for k,v in files.items()})
        for prefix in ("", "assets/", "base/assets/"):
            def check(items):
                archive = BytesIO()
                with ZipFile(archive, "w") as package:
                    for name, value in items.items():
                        package.writestr(prefix + name, value)
                return inventory(archive, prefix, vendor)
            self.assertEqual([r["tag"] for r in check(files)], ["v3.3.0", "v3.2.1"])
            for bad in ({"Engine/engine.json": b"new"},
                        {**files, "Engines/3.2/core/a.lua": b"changed"},
                        {**files, "Engines/3.1/other": b"extra"}):
                with self.assertRaisesRegex(ValueError, "Engines/"):
                    check(bad)


if __name__ == "__main__":
    unittest.main()
