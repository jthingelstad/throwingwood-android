import json
import tempfile
import unittest
from pathlib import Path
import engine_calls
from engine_calls import called, check, listed, sources, ROOT


class Scan(unittest.TestCase):
    def test_each_way_a_call_reaches_the_engine(self):
        files = [
            ("renderer/src/shared/A.kt", 'engine.call("hash"); s.aim("setTarget",obj()); begin("frame",args)'),
            ("ui/src/androidMain/B.kt", 'r.call("optionsOf",obj()); board.call("renameStart")'),
            ("pitch/src/shared/kotlin/com/throwingwood/pitch/Pitch.kt",
             'fun x()=call("announce",obj()); callOn(lua,"startMatch",args); lua.call("names.roll")'),
        ]
        self.assertEqual(set(called(files)), {"hash", "setTarget", "frame", "pitch.optionsOf", "renameStart",
                                              "pitch.announce", "pitch.startMatch", "names.roll"})

    def test_a_computed_name_must_be_a_known_forwarder(self):
        with self.assertRaisesRegex(ValueError, "computed name"):
            called([("ui/src/shared/C.kt", "engine.call(name,obj())")])
        called([("renderer/src/shared/kotlin/com/throwingwood/renderer/Session.kt", "        engine.call(method,args)")])

    def test_the_real_sources(self):
        names = called(sources())
        for known in ("apply", "hash", "new", "frame", "setTarget", "replayStep", "pitch.optionsOf",
                      "pitch.startMatch", "names.roll", "wood.palette"):
            self.assertIn(known, names)


class Diff(unittest.TestCase):
    def manifest(self, d, **fields):
        path = Path(d, "engine.json")
        path.write_text(json.dumps(dict(version="9.9.9", **fields)))
        return path

    def test_the_engine_mains_list_has_every_call(self):
        fixture = json.loads((ROOT / "scripts/fixtures/engine-main.json").read_text())
        self.assertEqual(len(listed(fixture)), 162)
        problems, _ = check([ROOT / "scripts/fixtures/engine-main.json"])
        self.assertEqual(problems, [])

    def test_a_missing_call_and_an_engine_without_calls(self):
        with tempfile.TemporaryDirectory() as d:
            problems, notes = check([self.manifest(d, calls=[dict(name="hash", since="0.2.0")])])
            self.assertTrue(problems and all("has no call" in p for p in problems))
            self.assertTrue(any("apply" in p for p in problems))
            problems, notes = check([self.manifest(d)])
            self.assertEqual(problems, [])
            self.assertIn("lists no calls (before 3.3.1): skipped", notes[0])


if __name__ == "__main__":
    unittest.main()
