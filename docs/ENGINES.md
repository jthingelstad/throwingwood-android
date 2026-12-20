# Engines

A match belongs to the engine major.minor it was started on (`match.engine`), for its whole
life. The policy, which engines a client carries and when one is dropped, is the web's
[docs/ENGINES.md](https://github.com/jthingelstad/throwingwood-web/blob/main/docs/ENGINES.md)
and the engine's `docs/PITCH.md` "Engines in one match". Dropping an engine is Jamie's call.
This page is how this app carries several: Android and the Steam builds alike.

## What the build carries

Every build from this tree, Android (debug, Preview, Play) and the three Steam images
alike, carries the same engines: **3.3 (v3.3.0), the newest, and 3.2 (v3.2.1) beside it.**
New matches start on 3.3; a pitch with a 3.2-only player (an older build, or another
client's store build) plays 3.2. Builds before this one carry 3.2 alone.

`scripts/vendor.py` names them, and nothing else does:

- `TAG`, the newest: `engine/src/main/assets/Engine/`, its golden driver and corpus in
  `engine/src/androidTest/assets/`.
- `OLDER`, newest first: each in `engine/src/main/assets/Engines/<major.minor>/`, its
  golden driver and corpus in `engine/src/androidTest/assets/engines/<major.minor>/`.
- `engine/src/shared/kotlin/com/throwingwood/engine/Supported.kt`, written by `sync`:
  OLDER's major.minors as compiled code. The app reads an older engine's assets only when
  this list names it.

Each engine is vendored byte for byte from its tag. `python3 scripts/vendor.py check` (CI's
first step) holds every carried engine to its own engine.json (every Lua file, nothing
unlisted), its corpus to its version, no folder OLDER does not name, `Supported.kt` to
OLDER, and every file to the lock, `scripts/vendor.json`.

## Adding an engine

When kubb-engine tags the next minor (3.3.0 was added beside 3.2.1 this way):

```sh
# in scripts/vendor.py: TAG = "v3.3.0", OLDER = ["v3.2.1"]
python3 scripts/vendor.py sync
python3 scripts/vendor.py check
./gradlew :engine:desktopTest :desktop:test :pitch:testDebugUnitTest
```

A patch of either: change its tag and sync. To stop carrying one: take it out of OLDER and
sync. The golden suite (`GoldenSuite`, on the JVM and on Android) runs every carried engine
against its own corpus (and holds each minor's corpus to its size: add the new minor's
count there); a failure is a determinism bug, never a fixture to regenerate.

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

`twoEngines` (desktop) gives the tests the build's own two engines when it carries an older
one, as it does now (3.3 and 3.2). While the build carries one engine the tests make a
second: `EngineCatalog.withOlderCopy`
writes the newest relabelled one minor below (3.2's is 3.1.9: version.lua's VERSION,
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
