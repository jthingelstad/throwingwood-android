# Engines

A match belongs to the engine major.minor it was started on (`match.engine`), for its whole
life. The policy, which engines a client carries and when one is dropped, is the web's
[docs/ENGINES.md](https://github.com/jthingelstad/throwingwood-web/blob/main/docs/ENGINES.md)
and the engine's `docs/PITCH.md` "Engines in one match". Dropping an engine is Jamie's call.
**4.0 carries 4.1 alone** (Jamie, 2026-12-26, of 3.3 and 3.2: "Drop both, then upload").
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
unlisted), its corpus to its version, no unnamed engine folder, `Supported.kt` to
OLDER, and every file to the lock, `scripts/vendor.json`.

## 4.0 games

`./gradlew :desktop:run` and `./gradlew :app:assembleDebug` both include the
4.1 hand for ordinary Kubb, Practice and every additional game. A match
kept on 3.3 or 3.2 is an old match: PLAY says it can no longer be continued, drops it
and the next PLAY starts a new one (`GameCore.droppedOld`).
The first guided throw stops at the marks, then a fresh field uses live timing.
A new solo game, Practice or an explicit **Invite** or **Make pitch** runs it
before starting a game or creating a pitch. Joining, watching, resuming and
moving together to another game go straight through.
Skip goes directly to the requested game. Menu → How to throw repeats the lesson
and leads to free practice.

After one completed game or on upgrade, Home's modes open: the games
allowed by the server. Offline guests retain the last validated public list.
Private grants belong to the signed-in account. A saved game or previous
pitch can be reopened without starting a new game.

- Baseball Kubb offers 6 through 9 innings and a batting-order choice for the
  opening winner.
- Power Kubb (Preview) adds moves bought with power earned during the game.
- Speed Kubb offers King Race and Kubb 99, alone or on a pitch with up to eight people.
- Local checkpoints are separate per game. The files are `baseball-4`, `power-4`,
  `speed-4`, `many-4` and `backyard-4`. Those are the guest paths. Signed-in
  players have their own files. A legacy `backyard` stays independent.
  If both exist, Resume opens the 4.1 checkpoint first.

The two web recordings in `desktop/src/test/resources/` come from the pinned
`FIXTURE_WEB` commit. `BaseballHandTest` verifies both using native Lua.
The test-only v4.0.18 reference shares identical files with 4.1.7 and uses
`reference-engine/` for its own manifest and any different files. Vendor check
verifies every module hash against each release's manifest. `LocalGameTest`
drives the desktop UI and writes pictures under `desktop/build/review/baseball/`.
The Android instrumented `GameTest` exercises the hand, bot and restore on its
own platform. Each release also runs its own golden corpus.

### Local pitches

Use the [loopback services](DESKTOP.md#local-account-experiment) and a separate
local account on each client. On the web test server set
`KUBB_STAGE_4=true KUBB_DEV_MODES=baseball,speed,power KUBB_DEV_PUBLIC_MODES=baseball,speed,power`
to exercise these games as players and guests. Start the desktop client
with `./gradlew :desktop:run --args=--local-accounts` and sign in from Home
with the local API's email code. On Android use the debug build and a local sign-in. Reverse the API and socket ports and
the [preview port](PORTING.md) on 4322. The staged web preview serves
`versions.json` with the social switches that let the Android app open pitches.
The mode, account and pitch service must all be available.
Baseball, Power and King Race share the invitation flow. For example:

1. Choose **Baseball Kubb → Play a friend**. Choose a throw level and 6 to 9 innings.
2. Choose **Invite** and share the invitation or copy its link. The host can
   change the innings while waiting.
3. From **Play a friend**, enter the code or paste the link.
   Choose **Watch** to observe without a seat or **Join** to play. Once both
   players have a seat, the host starts the game. Only the two players count.
4. Each side throws for first without seeing the other's throw. The winner picks
   who bats first. A player's turn waits for that player on disconnect.
   **Resume** reopens the last seated pitch for this account. **Your pitches**
   includes Baseball pitches on other devices. A code also works.
   After the final score, either player can choose **Play again**.

The host of an invitation can choose **Play something else** in the lobby
or on the finished board. This makes a new invitation and moves the group
after the original pitch confirms the switch. Observers stay observers.
A player without access stays on the old pitch. House pitches and games
in progress have no switch. Players and watchers use the same Emotes
picker during play and at the end. Solo reactions stay on this device.

`BaseballPitchTest` runs two seated games and a watcher against a loopback relay.
The desktop UI captures go to `desktop/build/review/baseball-pitch/`. For the
cross-client suite, build `./gradlew :desktop:mixedClasspath` and launch
`scripts/mixed-pitch` with `TW_SHARED_URL=http://127.0.0.1:PORT/kotlin`.
The local controller supplies one test account per process and the endpoints
for the local API and pitch server. The driver polls for commands, takes actions
through the desktop game, and reports the sequence and native engine hash while
settled. For a group switch, send `{"op":"move","variant":"power"}` as the
host. `state` includes `code`, `variant` and `observing` even in the lobby.
During Baseball or Power a state with `mayClaim: true` also accepts
`{"op":"claim"}`. Only the waiting member can claim and only once the server
deadline passes. It is test code only. Never send production accounts to the controller.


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
engine with no `calls` (3.3.0 and older) is skipped with a note;
the newest carried engine (4.1.7) is checked against its own list, so a call the engine
drops fails there.

## How each match picks its engine

`EngineCatalog` (engine module) holds them: `carries`, newest first; `engine(mm)`, made the
first time it is asked for and kept, each its own Lua state; `close()`. Each `Game` (Android
and desktop) owns one; only the newest is made at launch.

- **Solo, practice and local matches** start on the newest.
- **A kept solo match and a replay** play on the engine they name (`engine` in the save or
  replay) when it is carried; otherwise a replay is a record only, with the web's `OLD_REPLAY`
  sentence (`EngineWords`), and a kept match is dropped and the player told (`OLD_SAVE`). The board (`Session.use`, `PitchCanvas.use`) plays and draws
  from that engine, and goes back to the newest at home.
- **A pitch** (`Pitch`): the lobby's reducers run on the newest. The client announces every
  engine it carries (`pitch.announce`) and works out the next match's engine
  (`pitch.engineFor`: the newest the host and every seated player carry; a watcher never
  counts), says it again to the pitch whenever it changes (`me`), and as host makes the
  match on that engine's own `lineup`, `speakAs`, `startCheck`, `matchOptions` and
  `startMatch`. Every match runs on its `match.engine` (`Pitch.matchEngine`). A match on an
  engine this build does not carry is never played: the lobby shows `EngineWords.OLD_MATCH`
  and its actions are only counted. A client without the newest engine on the pitch means
  there is no shared engine, and START says everyone needs the current game.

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

The build carries 4.1.7 alone. While a
build carries one engine, `twoEngines` makes a second: `EngineCatalog.withOlderCopy`
writes the newest relabelled one minor below (3.3's is 3.2.9: version.lua's VERSION,
engine.json's version and version.lua's hash rewritten), so the two play alike but name
themselves apart. `EngineCatalogTest` (catalog, laziness, separate Lua states),
`TwoEnginesTest` (desktop: kept solo match, refusal, four two-client pitches) and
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
