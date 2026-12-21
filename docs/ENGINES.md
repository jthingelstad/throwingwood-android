# Engines

A match belongs to the engine major.minor it was started on (`match.engine`), for its whole
life. The policy, which engines a client carries and when one is dropped, is the web's
[docs/ENGINES.md](https://github.com/jthingelstad/throwingwood-web/blob/main/docs/ENGINES.md)
and the engine's `docs/PITCH.md` "Engines in one match". Dropping an engine is Jamie's call.
This page is how this app carries several: Android and the Steam builds alike.

## What the build carries

`scripts/vendor.py` names them, and nothing else does:

- `TAG`, the newest: `engine/src/main/assets/Engine/`, its golden driver and corpus in
  `engine/src/androidTest/assets/`.
- `OLDER`, newest first: each in `engine/src/main/assets/Engines/<major.minor>/`, its
  golden driver and corpus in `engine/src/androidTest/assets/older/<major.minor>/`.
- `engine/src/shared/kotlin/com/throwingwood/engine/Supported.kt`, written by `sync`:
  OLDER's major.minors as compiled code. The app reads an older engine's assets only when
  this list names it.

Each engine is vendored byte for byte from its tag. `python3 scripts/vendor.py check` (CI's
first step) holds every carried engine to its own engine.json (every Lua file, nothing
unlisted), its corpus to its version, no folder OLDER does not name, `Supported.kt` to
OLDER, and every file to the lock, `scripts/vendor.json`.

## Adding an engine

When kubb-engine tags the next minor (3.3.0 beside 3.2.0):

```sh
# in scripts/vendor.py: TAG = "v3.3.0", OLDER = ["v3.2.0"]
python3 scripts/vendor.py sync
python3 scripts/vendor.py check
./gradlew :engine:desktopTest :desktop:test :pitch:testDebugUnitTest
```

A patch of either: change its tag and sync. To stop carrying one: take it out of OLDER and
sync. The golden suite (`GoldenSuite`, on the JVM and on Android) runs every carried engine
against its own corpus; a failure is a determinism bug, never a fixture to regenerate.

## The calls the app makes

From kubb-engine 3.3.1 each `engine.json` lists `calls`: every method `kubbCall` answers,
with the release it arrived in. `scripts/engine_calls.py` (in CI's `changes` job, on
every pull request) reads every call this app's main sources make and checks each is in
every carried engine's list. The sources call the engine through `engine.call("x")`,
Engine's own `call("x")` and Session's `aim("x")` and `begin("x")` (the session's `x`),
and through a Pitch's `call("x")`, `callOn(lua, "x")` and `edit("x")` (`pitch.x`); a name
chosen in place counts each of its names. A name passed in as a parameter must be one of
the forwarders the script knows, so a new one fails until the script reads it. An
engine with no `calls` (3.3.0 and older) is skipped with a note.
`scripts/fixtures/engine-main.json`, the engine's main at 2d16fab (3.3.1), keeps the
check live before the app carries such an engine: when 3.3.1 or later is vendored, the
carried engine's own list is checked, and a call the engine dropped fails there.

## How each match picks its engine

`EngineCatalog` (engine module) holds them: `carries`, newest first; `engine(mm)`, made the
first time it is asked for and kept, each its own Lua state; `close()`. Each `Game` (Android
and desktop) owns one; only the newest is made at launch.

- **Solo, practice and local matches** start on the newest.
- **A kept solo match and a replay** play on the engine they name (`engine` in the save or
  replay) when it is carried; otherwise they are records only, with the web's `OLD_REPLAY`
  sentence (`EngineWords`). The board (`Session.use`, `PitchCanvas.use`) plays and draws
  from that engine, and goes back to the newest at home.
- **A pitch** (`Pitch`): the lobby's reducers run on the newest. The client announces every
  engine it carries (`pitch.announce`) and works out the next match's engine
  (`pitch.engineFor`: the newest the host and every seated player carry; a watcher never
  counts), says it again to the pitch whenever it changes (`me`), and as host makes the
  match on that engine's own `lineup`, `speakAs`, `startCheck`, `matchOptions` and
  `startMatch`. Every match runs on its `match.engine` (`Pitch.matchEngine`). A match on an
  engine this build does not carry is never played: the lobby shows `EngineWords.OLD_MATCH`
  and its actions are only counted. A 3.2-only client on the pitch keeps it on 3.2.

## Settings a pitch's engine lacks

`Pitch.newerRows(scene)` is the web's `newerRows` (src/ui/lobby.js): the rows of the newest
engine's card (`pitch.optionRows`) whose keys the next match's engine lacks, the Scene,
Kubbs and Games rows left out, each a `NewerRow(key, label, on)`. A row is `on` when the
newest engine's `optionsOf` holds a value other than its `OPTION_DEFAULTS`. The words are the
web's `contract/words.json` `lobby`, held by `WordsContractTest`: show such a row's value as
`LobbyWords.NEWER_VALUE` ("Not on this pitch") with `Pitch.newerNote()` ("Needs every
player on version 3.3."), and while any is on, `Pitch.newerOff(scene)` under the seats
("Kubb Stacking is off for this game: not every player has the newest Throwing Wood.").
`Pitch.unavailable(key, scene)` is the note for one setting, or null when it is available.
A setting is never hidden or dropped: the document keeps it for the next match on the newest.

## Testing with a second engine

The build carries 3.3 and 3.2 (since Kubb Stacking, engine 3.3.0); the golden suite,
`StackingTest` and the desktop two-engine tests (`twoEngines`) play the real 3.2. While a
build carries one engine, `twoEngines` makes a second: `EngineCatalog.withOlderCopy`
writes the newest relabelled one minor below (3.3's is 3.2.9: version.lua's VERSION,
engine.json's version and version.lua's hash rewritten), so the two play alike but name
themselves apart. `EngineCatalogTest` (catalog, laziness, separate Lua states),
`TwoEnginesTest` (desktop: kept solo match, refusal, three two-client pitches) and
`TwoEnginesPitchTest` (stand-in engines: speaking down, newer settings, an uncarried
match) use it.

To try an untagged kubb-engine as the newest, locally only (never vendor it): export its
tree (`git -C ../kubb-engine archive origin/main core session pitch tune version.lua
engine.json LICENSE`), relabel it (`EngineCatalog.relabel`, or by hand: version.lua's
VERSION and engine.json's version, e.g. 3.3.0-dev, and version.lua's hash), and point
`TW_NEWER_ENGINE` at the folder:

```sh
TW_NEWER_ENGINE=/path/to/engine ./gradlew :engine:desktopTest :desktop:test --tests '*TwoEngines*' --rerun
```
