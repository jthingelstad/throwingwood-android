# Porting and testing

**The web is the reference client** (AGENTS.md): its words, numbers, rules on screen,
[socket protocol](https://github.com/jthingelstad/throwingwood-web/blob/main/backend/pitch-server/PROTOCOL.md)
and [HTTPS contracts](https://github.com/jthingelstad/throwingwood-web/blob/main/backend/api/API.md)
come first, and its `docs/MULTIPLAYER.md` "What the iPhone app mirrors" applies here too.
**The iPhone app at 3.2.0 is the model for the native layout and touch**: compare the
current Swift views and their review images, especially HomeShell, MatchLook,
BoardView, ThrowHud, TimedThrow and TrayView. Some older review pictures still
show retired controls. Where the iPhone and the web disagree on a word or a
number, follow the web and say so in the pull request.

## The 4.0 hand

Android and desktop share the timed hand in `input`, the frame adapter in
`renderer` and the drawing and prompts in `ui`. A dial with `timing` supplies
the rates and both windows. The third press sends only the measured angles in
`hand`. Older engines still receive `touch`. The lesson caller opts into the
guided pauses with `Session.open(..., guided=true)` in Practice.

The first tests use the v4.0.18 examples from
[web #797](https://github.com/jthingelstad/throwingwood-web/pull/797)
(`eca79e87`, `tests/fixtures/baseball-hand.json`) while the app pins stay on 3.x.
`HandWindowTest` draws the real window with a supplied dial and inspects the
frame before it would reach the installed engine. It writes review pictures
under `desktop/build/review/hand`.

## Language

Settings offers Automatic, English, Svenska, Deutsch and Español. Automatic follows
Android’s ordered locales or SDL’s list on desktop, with JVM defaults when
SDL is unavailable. Regional variants such as es-MX and es-ES resolve to Español.
If no language matches, the game falls back to English. Only the guest override is
stored in local preferences. Signed-in choices come from the private account
on login and refresh. Clearing a choice sends JSON null. An automatic device
report sends only the account identifier and resolved device language.

Generate both Kotlin catalogs from a web checkout with the 4.x contract using
`python3 scripts/messages.py ../throwingwood-web/contract/words.json`.
`AboutCredits.kt` comes from the `about.json` beside it: Settings' About, as the web says it.
Add `--check` to compare without writing. `MessageCatalog.kt` carries the
shared message IDs and plurals. `WebPhrases.kt` carries shared authored
English phrases. Keep Android and Steam additions in `NativePhrases.kt`.

A language has a column in `Translation`, a code in `messages.py` and one in
`LanguagePreference.choices`: English, Swedish, German, Spanish, Danish, French and Dutch.
A line in `NativePhrases.kt` or `ChipRows.kt` without all six translations does not compile.
The web and the api have a new language first. Settings asks a player who reads anything but
English about wrong translations, and every feedback report says which language was on.

Read `LocalPhrases.current` at presentation time. Pass only authored text
and known option labels as keys. Use numbered arguments such as `{0}` for
names and values. Keep player text, links, Planet Kubb Notation, asset IDs
and the actions sent to the server or engine in their original form.

`LanguageTest` exercises persistence, session changes and loopback account
writes and renders Settings, Play, Setup, Scenes, Guide and Practice under
`desktop/build/review/language`. `PhrasesTest` checks the UI lookup keys,
local formatting, user text and presentation of known errors and results.

## Held to the web

The web's `contract/platforms.json` and every file it names, vendored by
`scripts/vendor.py` at the web commit `WEB` into `pitch/src/androidUnitTest/resources`
(with the engine and the iPhone's art; `check` also holds each named file to the hash
platforms.json gives it), keep this app in step with it:

- `contract/platforms.json` itself: its `switches` examples hold `ReleaseSettings.social`
  (`ContractTest`), its `input` control map and menu keys hold the action table and the
  pad glyphs, the menu button's ☰ included (`input` `ControlsContractTest`).
  Its `input.keys`, the web's key table, holds the desktop's keyboard (`input`
  `DesktopKeysContractTest`): every action whose `only` is null (every client's) does what
  it does on the web; Enter sends the Email and Code fields as the web's `submit` sends its
  forms; each action the desktop lacks must be `only` ["web"] and is listed there with why,
  as is the window's own F11.
- Its `references`, in `references/`: `social-contract.json` (the error scrubber and the
  directory's paging and row actions in `ContractTest`; who may act and a mixed pitch's
  engine in the desktop's `ContractTest`), `api-exchanges.json` (below), and API.md, PROTOCOL.md,
  `solo-3.3-seed22.json`, `pitch-transition.json` (both of engines this app no longer
  carries) and `replay-north-south.json` for reading.
- `contract/api-exchanges.json`, a recorded request and answer for every api route. The
  desktop's `ApiExchangesTest` holds the app to it:
  - every route the sources `send` is a recorded route with that method;
  - every recorded route is one the app calls or is listed with why not;
  - each exchange of a called route is served from 127.0.0.1 through the app's own
    `Transport`, with its status, refusal and session handling checked;
  - each answer that succeeds is decoded with what the app reads from it: its readers
    (`GameLog`, `PitchList`, `PitchChips`, `Gifts`, `ApiReaders`) and the fields its
    screens read.

- `contract/words.json`, the words, names and numbers other clients mirror. Each test
  holds what this app has equal to it and lists every other entry with why, so a new or
  renamed entry fails until it is taken or listed:
  - `WordsContractTest`: the lobby's words (`LobbyWords`, `PitchSocial`) and Your games;
    `WordTablesContractTest`: `active` (`ACTIVE_*` in `Pitch.kt`), `away`, `pin`, `chips`,
    `pitchCard`, `you`, `end`, `outOfStep` and `scene`.
  - `AnalyticsContractTest`: every name `Counts` counts is one of the contract's screens
    and actions (the only names a client may count), and each platform label is spelled
    as the contract spells it: `Android`, and `steamPlatform()` for each OS and CPU a
    Steam build ships for.
  - `ApiContractTest`: the push device's `platform` and the error reports' `client`
    (`ApiNames`): `android`, and a Steam build's `steam`, both api fronts.
  - `NumbersContractTest`: the reconnect backoff, keep-alive and emote timings and limits
    (`Tunes`), the shared numbers this app has.
- `backend/pitch-server/conformance/`, the pitch server's recorded exchanges.
  `ConformanceTest` replays each through `Pitch` with a stand-in socket and engine (its
  rules are the folder's README); a scenario this app does not pass is listed in the test
  as a known gap with the reason.

To take a newer web: set `WEB` in `scripts/vendor.py` to a commit on the web's `main`,
run `python3 scripts/vendor.py sync` (from a worktree kept elsewhere, with
`THROWINGWOOD_REPOS` set to the folder holding the other checkouts), then
`./gradlew :pitch:testDebugUnitTest :input:desktopTest :desktop:test`. A new
web word or scenario that fails is a parity finding: fix it here, or list it with the
reason. Never change the web's files to fit this app.

## Layers

The Android and desktop applications share five Kotlin Multiplatform
libraries. See [Desktop](DESKTOP.md) for the desktop prerequisites,
screenshots and test commands. The rest of this guide covers Android.

* **engine** exposes one Engine API over JNI. The NDK and host clang both
  build `engine/src/main/cpp` with Lua 5.4.5, renamed musl 1.2.5 math and
  FP contraction disabled. The engines carried, how each is chosen and how
  one is added are in [Engines](ENGINES.md). Both hosts load the same assets
  and run the same golden suite, for every carried engine.
* **renderer** projects engine poses and draws the same scene into Android
  Canvas or Skia. Android uses Choreographer for playback and animation.
  TimedThrow measures the three input events against the Apple power fixture.
* **pitch** shares OkHttp, revision 3 sockets, hash checks and the save
  format. Its Android Vault uses Android Keystore for credentials, reconnect
  keys and pending reveals. Checkpoints use AtomicFile.
* **input** owns the [action table](../input/src/commonMain/kotlin/com/throwingwood/input/Actions.kt).
  Android passes touch, gamepad KeyEvent and joystick MotionEvent timestamps
  through it. Touch hides controller hints and focus rings.
* **ui** holds the Compose screens. The shared Home cards, setup, scenes,
  score, meter and menus use the same type and art on both platforms.
  Android keeps its AndroidView, lifecycle ViewModel, DataStore and online
  screens in `ui/src/androidMain`. Resources stay at their pinned paths.
* **app** owns the Android entry point, manifest and build variants.
  Android 10 is the minimum. The two native ABIs are arm64-v8a and x86_64.
  **desktop** owns the JDK 21 window, event dispatch and app data location.

## Build and verify

Set JAVA_HOME to JDK 21 and ANDROID_HOME to the Android SDK directory. Use
the wrapper checked into this repo. Install the packages in the workflow.
With a single test emulator running, check both native build types.

```sh
python3 scripts/vendor.py check
./gradlew testDebugUnitTest :app:assembleDebug :app:bundleRelease
scripts/check-native
./gradlew :app:connectedDebugAndroidTest
./gradlew :engine:connectedDebugAndroidTest
./gradlew :engine:connectedReleaseAndroidTest -PengineTestType=release
```

The engine tests compare the Apple math probe and every golden match of each
carried engine against its own corpus (4.1's 35 matches). Never refresh expected results to make these tests pass.

`-PgoldenShard=k/n` on `:engine:desktopTest` (or
`-Pandroid.testInstrumentationRunnerArguments.goldenShard=k/n` on the
instrumented run) plays every n-th match from the k-th; the shards together are
the whole corpus. CI runs them side by side to stay near five minutes
(`scripts/ci.py`):

- the JVM goldens in three shards on Linux and Windows and two on macOS;
- the release library's goldens on the x86_64 emulator in six shards;
- macOS goldens only when the native library or the engines' own files change;
- the app's instrumented tests only when its screens, input or app code change,
  with main's push running them after a PR that left them out, and every nightly.

The emulator boots from a cached AVD snapshot.

**The Macs run after the merge.** GitHub gives the account five Macs at a time, for every
repository, so a pull request does not wait for the four Mac jobs (`golden` twice, `engine`
and `package`) unless it changes a file that may build differently there: the C sources, a
module's build file, the app image's checks or anything `scripts/ci.py` does not know. The push
that merges it to `main` or an `integration/` branch runs the ones it left out, and the
nightly run and `gh workflow run check.yml --ref <branch>` run all of them. So a break only
on macOS shows on the branch after the merge: look at that run before naming a commit for a
release. Before the merge, on an Apple silicon Mac:

```bash
./gradlew :engine:desktopTest :desktop:assemble :input:desktopTest :desktop:test && scripts/check-desktop-native
```

The first of those plays every golden through the macOS library, as the two Mac `golden`
jobs do. Android's own arm64 library is not in any CI run: play its goldens on the release
candidate with one arm64 emulator attached (docs/PREVIEW.md):

```bash
scripts/device-goldens
```

To import the pinned sources from sibling repositories run
`python3 scripts/vendor.py sync`. The lock records the exact Apple revision
and every vendored file hash. The power test CSV is from the same Apple
renderer fixtures. The chip pictures are the web's public/art/emotes/chips at the
`CHIPS` commit, at 72, 144 and 288 px: `Chip` draws the smallest that covers its size.
Desktop packs the same files (`processResources` in `desktop/build.gradle.kts`).
The landing stills and emote button are from the web repo at 06791586 under
public/landing and public/art/emotes. The modes' pictures and Home scenery are the web's SVGs
at 353963dc, kept in `art/modes` by `scripts/vendor.py sync`. Neither platform draws SVG,
so `uv run --with pillow python scripts/mode-art.py` draws them with Chrome into
`app/src/main/assets/modes` (600x450 and 1500x1000 WebP), and `vendor.py check` fails when
a source has changed since it was drawn.

### The build

The Android build runs independently of SDL3. Every plugin and library version is in
`gradle/libs.versions.toml`; the build files name them as `libs.…`.

`gradle.properties` keeps two of AGP 9's compatibility flags, because the build fails
without either:

- `android.builtInKotlin=false`: with AGP's built-in Kotlin, the KMP modules
  (`kotlin("multiplatform")` beside `com.android.library`) and the app's
  `org.jetbrains.kotlin.android` both register a second `kotlin` extension.
- `android.newDsl=false`: Kotlin Gradle plugin 2.2.10 still casts the Android
  extension to the old `BaseExtension`.

Both go when the libraries move to the Android KMP library plugin
(`com.android.kotlin.multiplatform.library`) and the app to built-in Kotlin, before AGP
10. The separate debug and release instrumented suites of `:engine` move with them.

Debug and self-built APKs sign with this project's own debug key store,
`~/.android/throwingwood-debug.keystore`, which the build makes with keytool the first
time (`-PdebugKeystore=path` moves it). It is not the machine's shared
`~/.android/debug.keystore`, and no release key is ever in Gradle: Preview and Play
builds come out unsigned and the build refuses a signing config on either
([PREVIEW.md](PREVIEW.md)).

### Licence notices

`ThirdPartyNotices` (in `buildSrc`) writes `third-party-notices.txt` into each package:
the app's assets (`assets/third-party-notices.txt`, every variant) and the desktop
depot's `licenses/`. It lists every bundled library with the licence its Maven POM (or
parent POM) names, then the full texts of what is bundled from source (this game,
kubb-engine, Lua, musl's maths and the two fonts), then every LICENSE and NOTICE text the
libraries' jars carry, each once. `./gradlew :app:debugThirdPartyNotices` or
`:desktop:thirdPartyNotices` writes it alone.

Settings shows it under **Open-source licenses** (`Page.NOTICES`, `NoticeList`), a plain
list of its paragraphs: Android reads the asset (`NoticesTest` on a device); the desktop
finds `licenses/` beside the launcher from the jars' folder in each OS's image and adds
SDL3's (`NoticesTest`, and the packaged image's `--self-check`). A development run of the
desktop has no notices and says where they ship.

## Visual checks

The board, opening camera, still Park and scene tiles use the same Canvas
renderer. The display pieces never enter the live session. Ground impacts
are requested once per engine. Effects use the recording clock during
playback and the UI clock for the king celebration. Reduce Motion stops the
camera shake, opening and ambient motion.

To take an offline comparison set, use a disposable Android emulator with
a fresh guest debug install. Use the local endpoints below. The opt-in
instrumentation test uses seeded matches and disables the Backyard save
callback. Run it separately from connectedDebugAndroidTest, which removes
the installed package and its screenshots at the end.

```sh
./gradlew :app:installDebug :app:installDebugAndroidTest
adb shell am instrument -w -e class com.throwingwood.app.ReviewTest -e review yes \
  com.throwingwood.app.debug.test/androidx.test.runner.AndroidJUnitRunner
mkdir -p build/review
adb exec-out run-as com.throwingwood.app.debug tar -cf - -C files/review . | tar -xf - -C build/review
```

Capture on a portrait phone first. Compare the nine aim, arc and flight
views, result, menus, settings, score sheet, setup and scene picker against
the Apple review set and the current Swift views. The winner fixture uses
a resignation. Landscape captures the common menus, aim and end card. Check
the real three-tap throw, a skip, a pause, opening dismissal and a change
of scene by touch as well. The stills cannot verify motion or input pacing.

## Local multiplayer

The debug application ID is com.throwingwood.app.debug. Release emulators
also select loopback. Only the debug manifest permits cleartext loopback
traffic. Never use a live API, live socket, real address or live sign-in
code for QA. From a separate web checkout use its normal local build, with
the emote assets available. Run each server in its own terminal.

```sh
node tools/pitch-dev.mjs --port 8797
node tools/preview.mjs
```

Connect an Android emulator to those services. Its API port forwards to
the local pitch server, which includes a memory account store and fake mail.
The preview must be on port 4322. Run the normal instrumented suite
**before** forwarding ports. OfflineLaunchTest simulates losing and
regaining the signal by binding port 8798 itself.

With one disposable emulator running, run just the two server tests.
The first checks a bot pitch against a spectator. The second plays the
sealed opening, reconnects a player and checks both engines agree.

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb -e install -r -t app/build/outputs/apk/debug/app-debug.apk
adb -e install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -e reverse tcp:8797 tcp:8797
adb -e reverse tcp:8798 tcp:8797
adb -e reverse tcp:4322 tcp:4322
adb -e shell am instrument -w -e loopback yes \
  -e class 'com.throwingwood.app.GameTest#loopback,com.throwingwood.app.OnlineTest#twoPlayersThrowForFirstAndReconnect' \
  com.throwingwood.app.debug.test/androidx.test.runner.AndroidJUnitRunner
for port in 8797 8798 4322; do adb -e reverse --remove "tcp:$port"; done
```

To see the gift card (the web's backend/api/API.md "Gifts"), start the
pitch server with `KUBB_DEV_GIFTS` naming a file of test gifts, as that
section's "On this machine" shows, and sign in on the emulator with the code
in its log. The app asks as the account is heard and each time the player comes back, at
most every five minutes (`GiftAsks`); change a gift's `id` in the file to see it again. A
gift whose emote the catalog does not have yet is held back and never marked seen.

## Distribution and remaining checks

For direct installation, see [tester APKs](PREVIEW.md). Only the Play
release uses the application ID com.throwingwood.app. Its bundle is unsigned. Supply
the distribution signing configuration outside this repository. A closed
test build uses `-PplayBeta=true`. Never use that switch for the public track.
The web deployment needs the Play app signing certificate fingerprint in
ANDROID_CERT_SHA256 before Android will verify the HTTPS links.

Firebase messaging stays off until the player opts in. Distribution builds
can supply google_app_id, google_api_key, project_id and gcm_defaultSenderId
as private Gradle properties. Do not commit a client configuration. The API
needs a separate server credential for FCM. Without configuration the app
can follow pitches and leaves notifications unavailable. Verify with a
designated test project before distribution.

Before release, compare every scene and camera on phones and tablets with
the iPhone build. The native scene dressing, animations, feedback and some
menus are still approximations. Exercise interruptions, reconnections,
typed names, rewards, purchases, cross-client matches, screen readers and
large type on real devices. Distribution, verified app links, push delivery
and Play metadata require owner configuration.

## Lint and warnings

A Kotlin compiler warning fails the build, in every module and its tests
(`build.gradle.kts`). `./gradlew :app:lintDebug` runs Android lint over the app and the
modules it uses, and any finding fails it; CI's `lint` job runs it beside the build. Fix a
finding, or put `@SuppressLint` on the declaration with the reason. What lint is told to skip
everywhere is in `app/build.gradle.kts`, with why: newer versions of other people's
libraries, and style.

One skipped check is a question about the product. `allowBackup` is false, but on Android 12
and later a phone-to-phone transfer still copies the app's data unless
`dataExtractionRules` says not to.

The workflows name each action by its commit, with its version beside it. GitHub's dependency
alerts are on, and `.github/workflows/dependencies.yml` tells GitHub what Gradle resolves,
since it cannot read a Gradle build by itself.

## Additional regression checks

The two-player loopback test exercises sealed opening throws, simultaneous
reveals and rebuilding the log after reconnect. The Android fixture tests
use the iPhone timed-power cases for Easy, Standard and Hard. The native
symbol check examines both ABIs in the packaged APK and bundle.

Release builds on physical devices can submit only the fixed screen and
action counts in Counts.kt. The collector, three-minute batch and daily
in-memory random ID follow the Apple analytics rules. No player or pitch
values are accepted. Debug, emulator and instrumentation runs disable it. A desktop build counts only when pointed at production
([Desktop](DESKTOP.md#pointed-at-production)), with its Steam platform.

The same builds report the app's own errors as the Apple apps do: `POST
/api/report` with `kind: "error"` and `client: "android"` (the web's API.md,
"An error report from an app"). A caught error that is not a refusal, a
network failure or a cancellation is sent with its type, message and the
app's own `module/File.kt:line` frames, scrubbed of addresses' queries,
pitch codes, tags, UUIDs and home folders. A JSON error sends only its type.
A pitch message that puts the match out of step (a hash that differs, a
message the app cannot apply) is reported too. A crash is written to a
private file, with its version, build and engine, and sent at the next launch. Each
distinct error goes once a launch, at most 5 a launch and 20 a UTC day,
never retried, and only while versions.json's `features.errorReports` is not
false. A Lua failure keeps the engine's error text, printable ASCII only. The
stack is at most 60 lines and 8000 characters, the whole report 200 KB.

### Error reports, version 2

A report carries `v: 2` and what leads to the cause (the web's API.md "An
error report", "Version 2"; Jamie, 2026-12-18). `pitch/.../ErrorDetail.kt` is the
web's `src/net/error-detail.js` and `src/net/crumbs.js`, held to the web's own test cases:

- `context`, the moment: time since launch, in the background or not, online,
  the pitch connection, the screen, the board's phase and need, whose turn,
  the turn, the actions so far, the computer's level, the scene, the settings
  that change play, Android's version (`15`), the device's class (phone or
  tablet, never its model), the window in dp, the density, the memory in use
  and the last `onTrimMemory` warning (`ErrorMoment.kt`).
- `crumbs`, the last 30 things that happened: screens (the counts' names, and
  `/<page>` for the rest), buttons pressed (an `id` given in code on `Act`,
  `Quiet`, `MenuRow` and `SmallAction`, never their words; a button without one
  leaves no crumb), the engine's action types, counted actions, the pitch
  connection, the app going to the background and back, the network and
  memory warnings, and an earlier error's type. A name that is not a short
  token, or is shaped like a pitch code, is dropped.
- `game`, the session's trail (`Session.trail()`): solo from its track, online
  from the snapshot when the match was installed here with every action since,
  practice as its options and steps. Every team and player name becomes
  `Team A` or `Player A1`, every player id `paa`, every member id `member1`.
  An id is swapped only where the engine keeps a player (the web's
  `IDENTITY_VALUES` and `IDENTITY_OBJECTS`, web #538), so a player called Turn
  never renames the snapshot's own `turn`; names are also swapped as words
  inside other text. A part that still holds a name is left out and listed in
  `cut`, and the
  whole is at most 180 KB. A crash keeps the detail as it stood at the crash.
  `ErrorReportsTest` on a device plays the placeholder start through its
  actions on the native engine and reaches the placeholder snapshot's hash.

Over 200 KB the game goes first, then the crumbs, then the stack. The api
checks each part and drops one that is not as specified; the error is kept.

The release is not minified (`isMinifyEnabled = false`), so its frames are
the source's own `module/File.kt:line` and there is no R8 mapping to keep. If
minify is ever turned on, keep each build's `mapping.txt` with its version
and build number, as the iPhone app keeps its dSYMs, or the frames cannot be
read.

#### Match tags

A report's `context` may carry the match's tags (web #539, the web's API.md
"Tags"), each only in its one form (`#` and 8 of `23456789ABCDEFGHJKMNPQRSTVWXYZ`):

- `pitchTag`, the pitch's own (its document's `pitchTag`), on any pitch match,
  while accounts and names are on, as the web's `pitch.pitchTag()`.
- `gameTag`, a solo match's, once the api has kept it (`game`'s answer),
  while that match's end card shows.

Never a player's tag: no field carries one, and the api refuses `playerTag`.
A tag lets a report be found from its match, so a report that carries one is
linked to the account that played it, which `/privacy/` has to say (Jamie's decision,
2026-12-18; the web and the iPhone send the same).

Play's Data safety answers: diagnostics (crash logs and other
diagnostic data), collected, not linked to the player, not shared, and none
of it is a name, an id or anything typed.

## The modes on Home

Home is the web's `src/ui/look/modes.jsx`, in `HomeModes.kt`: the mode's scenery behind,
its picture in the middle with an arrow either side, its own card and tiles. A swipe, an
arrow, or left and right on the keyboard or a controller while the picture has the focus
goes to the next mode, round the end. A press on the picture opens the picker of all four.
The mode and its bot's level are kept on the device (`home-modes`). In a mode the first
tab is Games. The large layout (cards in the corners) starts at 1100x600, as on the web;
a phone on its side has the picture beside the card. The blur behind the picker needs
Android 12.

The web's docs/MODES.md "Who may open one" is the rule (`Game.offers` in `Modes.kt`). A new
player sees Baseball, Power and Speed Kubb greyed with a lock and the web's line, and
nothing on them starts a game. They open, with no restart, when
`HandProgress.returning` turns true: a match finished here, a throw from before 4.0, or a
game on the signed-in account, asked for again when a pitch is left or the app comes back. An early 4.0 build
opened them after one throw or the lesson: a kept yes stays a yes. A paused mode is left
out; one with a game under way offers the way back. An invitation opens its mode for anybody.

## Served emotes and badges

The 4.0 Badges screen has a Mode badges switch. Each mode’s setup also opens
its own groups and the shared group. The signed-in player’s
`GET account/badges?variant=any` supplies the groups, descriptions, thresholds,
earned levels and art paths. Pages discard these on an account or access
change. Only public art stays cached. The 26 sample definitions under desktop
test resources exercise the current translations and tier art paths.

On a mode’s end card, `ModeLedger` polls `account/games?variant=` by the solo
upload’s id or by pitch code and match number. A verified payment can precede
the badge count. Open Your games later to see delayed results. Guest games
stay on the device even after sign-in. Only the server can grant chips,
badges or records. The device clock in a solo race is private.

Android and desktop share the Locker, Shop, picker and badge progress. Their
catalog reader uses the existing site endpoint and caches public assets without
account cookies. Reopening the Locker after five minutes rechecks the three
JSON files. An unknown reaction can ask sooner. A mismatched sound revision
plays silently and is eligible for another check after thirty seconds.
A badge draws the kept copy of the site's 256 px picture, else the one the app carries.
Once it is on the screen, `BadgeArt` asks the site for a newer one: at most once a day for
each picture, by its ETag. A whole PNG of at most 1 MB is kept and takes the drawn one's
place; anything else changes nothing. The copies take at most 24 MB, and another app
version (or Android version code) deletes them, so they never hide newer carried art. The
default desktop build has no site and draws the carried pictures.
The public files contain no ownership information. Purchases and favorites come
from the signed-in account, and a purchase rejoins an open pitch with a new card.

New emotes and badges in the current schema and media formats need no app update.

## The bots' emotes

The bots emote in the Backyard and on a pitch with bot seats (engine 3.2.1 `banter`; the
web's docs/EMOTES.md "Bots"). `Session.banter` asks the engine once each applied action has
played, from the session's `changed` hook; `Session.banterAnswer` asks when the player sends
an emote. The engine picks the moment, the bot and the emote by level and keeps the caps.
`Game.botEmote` shows it as the single bubble after the engine's delay, with the bot's name,
at the opponent's place (the near one for a bot on the player's side), and drops it if a
throw is playing by then. It shows whenever emotes are on, signed in or not, and nothing is
sent or counted.
