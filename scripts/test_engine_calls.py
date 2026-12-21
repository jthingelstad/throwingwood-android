import json
import tempfile
import unittest
from pathlib import Path
import engine_calls
from engine_calls import called, check, listed, sources, ROOT


class Scan(unittest.TestCase):
    def test_each_way_a_call_reaches_the_engine(self):
        files = [
            ("renderer/src/shared/A.kt", 'engine.call("hash"); s.aim("setTarget",obj())'),
            (engine_calls.SESSION, 'begin("frame",args)'),
            ("ui/src/androidMain/B.kt", 'r.call("optionsOf",obj()); board.call("renameStart"); r.edit("joinTeam",obj())'),
            ("ui/src/shared/C.kt", 's.aim(if(row==0)"stepArc" else "stepSide",obj("step" to 1)); prefs.edit().apply()'),
            (engine_calls.ENGINE, 'fun call(method: String)\nversion = call("engineVersion").getString("version")'),
            (engine_calls.PITCH, 'fun x()=call("announce",obj()); callOn(lua,"startMatch",args); lua.call("names.roll")'),
        ]
        self.assertEqual(set(called(files)), {
            "hash", "setTarget", "frame", "pitch.optionsOf", "renameStart", "pitch.joinTeam", "stepArc",
            "stepSide", "engineVersion", "pitch.announce", "pitch.startMatch", "names.roll"})

    def test_begin_is_sessions_alone(self):
        self.assertEqual(called([("ui/src/shared/D.kt", 'matchEnd.begin("x",n); begin("y")')]), {})

    def test_a_computed_name_must_be_a_known_forwarder(self):
        for rel, code in [("ui/src/shared/C.kt", "engine.call(name,obj())"), ("ui/src/shared/C.kt", "r.edit(what,obj())"),
                          (engine_calls.ENGINE, "call(method,null)"), ("ui/src/shared/C.kt", "s.aim(next(),obj())")]:
            with self.assertRaisesRegex(ValueError, "computed name"):
                called([(rel, code)])
        called([(engine_calls.SESSION, "        engine.call(method,args)"),
                (engine_calls.PITCH, 'val next=call(method,args.put("doc",doc)); lua.call("pitch.$method",args)')])

    def test_the_real_sources(self):
        names = called(sources())
        for known in ("apply", "hash", "new", "frame", "setTarget", "replayStep", "pitch.optionsOf",
                      "pitch.startMatch", "names.roll", "wood.palette", "engineVersion", "useTune", "setClient",
                      "stepArc", "stepSide", "pitch.setOptions", "pitch.joinTeam", "pitch.backToLobby"):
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
