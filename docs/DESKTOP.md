# Throwing Wood on desktop

Run the game from source on macOS arm64, Linux x64 or Windows x64. Home
opens offline.
Choose **Practice** for batons or kubbs, or **Play** for a Backyard match
against a bot. **Change** opens the scene, team and match options.
**Resume** restores the last Backyard checkpoint.

[Home](desktop/home.png) · [Power during a throw](desktop/throw.png) ·
[Gamepad focus](desktop/focus.png) · [Placing a penalty kubb](desktop/penalty.png) — 1280 × 800
captures of the Compose content.

## Build and run

Use JDK 21 for both Java and Gradle. Set `JAVA_HOME` to the JDK root so CMake
can find JNI. Put clang, CMake 3.22 or newer and Ninja on PATH. Install SDL3
3.2 or newer with development headers and its CMake package. The desktop
tests and app build the native libraries automatically. A desktop-only
build needs no Android SDK.

On Apple silicon with Xcode command line tools and Homebrew, run

```sh
brew install openjdk@21 cmake ninja sdl3
export JAVA_HOME="$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home"
export PATH="$JAVA_HOME/bin:$PATH"
```

On Linux use the distribution's JDK 21, clang, CMake, Ninja and SDL3
development packages. If SDL3 is installed in a separate prefix, add it to
`CMAKE_PREFIX_PATH`. The [Linux CI job](../.github/workflows/check.yml)
uses SDL 3.2.22. A graphical session is needed to open the window.

On Windows x64 use the LLVM clang (`clang`, not `cl`) with the MSVC
toolset: a Visual Studio or Build Tools install with the C++ workload and
the Windows SDK, and LLVM, CMake and Ninja on PATH. Run Git Bash, or any
shell, from the **x64 Native Tools** prompt, so clang finds the Windows
SDK, the UCRT headers and the linker. Unpack SDL's official
`SDL3-devel-3.2.22-VC.zip` and add its folder to `CMAKE_PREFIX_PATH`:

```sh
export JAVA_HOME="<your JDK 21 folder>"
export CMAKE_PREFIX_PATH="<the unpacked SDL3-3.2.22 folder>"
```

The build copies `SDL3.dll` beside `gamepads.dll`, and Gradle puts that
folder on PATH for `run` and `test`, since Windows looks for a JNI
library's own dependencies on PATH. The [Windows CI job](../.github/workflows/check.yml)
does the same with SDL 3.2.22.

From the repository root on any platform, run

```sh
./gradlew :desktop:assemble
./gradlew :desktop:run
```

**F11** or **Alt+Enter** switches between the window and fullscreen. Settings
also has a fullscreen toggle. Losing focus cancels a swing. Close the window
to quit. No Steam client, sign-in or server is required.

## The packaged app

`./gradlew :desktop:packageAppImage` builds a self-contained app image for the
OS it runs on, what a Steam depot holds (Steam installs files; there is no
installer). It needs only the build tools above; on Linux also `patchelf`.
The image lands in `desktop/build/depot/<os>/`:

| OS | Launcher | Native libraries |
| --- | --- | --- |
| macOS | `Throwing Wood.app` | `Throwing Wood.app/Contents/app/native/` |
| Windows | `Throwing Wood.exe` | `app/native/` |
| Linux | `bin/Throwing Wood` | `lib/app/native/` |

Beside the launcher are `game_actions.vdf` (Steam Input's actions, see
[STEAM.md](STEAM.md)) and `licenses/` (SDL3's zlib license, Lua's and musl's,
which are compiled into `kubb`, the engine's and this repository's, and
`third-party-notices.txt`, every bundled library's licence and notices, docs/PORTING.md
"Licence notices"). The Java runtime's own notices are in its `legal/` folder.

* **Runtime.** jpackage from the JDK 21 toolchain links a runtime of only the
  modules the jars use, listed in `runtimeModules` in
  [`desktop/build.gradle.kts`](../desktop/build.gradle.kts). The task runs
  `jdeps` on the jars first and fails if it finds a module the list leaves
  out. `jdk.crypto.ec` is listed by hand: TLS needs its SunEC provider and
  jdeps cannot see a service.
* **Native libraries.** `scripts/stage-desktop-natives` copies `kubb`,
  `gamepads` and the SDL3 that `gamepads` was linked against into
  `native/`, which the launcher puts on `java.library.path`
  (`-Djava.library.path=$APPDIR/native`). None of them reaches for a
  Homebrew or system SDL3: on macOS `gamepads` loads
  `@loader_path/libSDL3.0.dylib`, its build rpaths are deleted and the
  changed libraries are signed ad hoc again; on Linux its RUNPATH is
  `$ORIGIN` alone; on Windows `SDL3.dll` sits beside `gamepads.dll` and
  `Gamepads` loads it first, since Windows does not look beside a DLL for
  its imports.
* **Steam.** A build given the Steamworks SDK also holds the Steam bridge and Valve's
  library ([STEAM.md](STEAM.md#build-the-bridge)). CI's images have neither.
* **Version and icon.** The version is Android's `versionName`; the icon is
  the Android launcher art (`king.png`) as `.icns`, `.ico` or `.png`.

Check an image with

```sh
scripts/check-app-image
```

It runs the image's own launcher with `--self-check`, which opens no window:
it loads both native libraries, plays the first golden match on each
carried engine to its first throw, checks both hashes against that minor’s
vendored fixture, starts SDL3's
gamepads, finds SunEC, prints one line and exits 0. Then it runs
`scripts/check-desktop-native` on the libraries as packaged. The **package**
job in CI builds the image on macOS, Linux and Windows with SDL 3.2.22
built for release, moves every other SDL3 out of the loader's reach, runs
this check and keeps each image as a `tar.gz` artifact for a week. The macOS
image runs on macOS 12 or newer (`MACOSX_DEPLOYMENT_TARGET`).

A local build ships whichever SDL3 it was linked against (Homebrew's on a
Mac); the CI images are the ones to keep. They are unsigned: macOS
Gatekeeper and Windows SmartScreen warn about a copy downloaded from CI.

## Controls

The [binding table](../input/src/commonMain/kotlin/com/throwingwood/input/Actions.kt)
implements the touch, mouse and keyboard, and controller columns of the
December 19 input plan (`INPUTS.md`). It resolves a physical input in the
context of the pitch, playback or a menu. The same Throw action advances
**THROW → POWER → RELEASE**. Set power at the white stripes and release at
the gold mark. A held throw button cannot supply a second tap.

| Action | Mouse and keyboard | Gamepad, Xbox positions |
| --- | --- | --- |
| Throw | THROW, Space or Enter; once the swing runs, a click anywhere | A or right trigger |
| Aim | Click a kubb, drag the target, or arrows | Left stick, LB/RB step between kubbs |
| Stand | Drag the thrower's mark, or W A S D | Right stick |
| Plan | R/F for arc, Q/E for tilt or spin | D-pad up/down picks the row, left/right changes it |
| Skip playback or a bot turn | Space | A |
| Back | Esc | B |
| Menu on the pitch | Esc | Start/Menu |
| Menu on Home, the lobby, the end card | (Esc is Back) | Start/Menu |
| View | V | Y |
| Power Kubb's moves | P | X |
| Move focus | Tab or arrows | D-pad or left stick |
| Another mode, on Home's picture | Left/right arrows | D-pad or left stick, left/right |
| Select | Enter or Space | A |
| Send the Email or Code field | Enter | |
| Next / previous | Page Down / Page Up | RB / LB |
| Place a penalty kubb | Arrows, then Enter on Confirm | Left stick, then A on Confirm |

A held stick or d-pad direction repeats as on the web: the first repeat after
340 ms, then one every 110 ms until it is let go (`Repeater` in the binding
table). A held key repeats at the system's rate, as in a browser. Buttons
never repeat, and the right trigger is one tap until it is released.

Start opens Settings on Home and in the lobby (the web's gear; the guest
lobby has no menu of its own yet), the pitch menu on the board and the end
card, and closes the pitch menu again. On other screens it does nothing and
B goes back. On the keyboard Esc stays Back on every menu screen, as on the
web, so the keyboard reaches Settings through the gear in Home's top-right
corner, beside Account or Sign in. Home has no Settings or How to throw
buttons of its own (Jamie, 2026-12-20): How to throw is in Practice's menu.

When a penalty kubb waits for you to place it, the Confirm button takes focus (as the
web's panel does). The left stick or the arrows move the kubb 0.05 m a step
from the engine's proposed spot, kept inside the need's bounds; the d-pad and
Tab still move focus. Confirm places it; a spot the engine refuses shows its
reason and keeps the kubb where it is. The raise row's Auto takes focus the
same way.

Baseball Kubb's field kubbs left standing are placed the same way, by the side that defended,
one after another (`Placement.kt`, the web's `src/game/placement.js`). The kubb slides along the
free stretches of its baseline only, by click, drag, stick or arrows, and a step into a taken
stretch goes past it. This placement has the web's camera and panel. The kubbs in
`need.variant.first` are then drawn red on the pitch and the map.

The last device used determines the prompts. PlayStation and Switch pads
show their own labels at the same physical positions. Touch uses Android's
tray and gestures. There is no rebinding screen.

The latency check is under Settings. Tap when the ring crosses the gold line.
The check uses the median of the last six valid offsets across eight sweeps,
warns about uneven samples and limits the correction to 0–250 ms. Accept the
result to save it. Repeat after changing displays or docking.

## Playing it from a terminal

`./gradlew :desktop:live -Pdir=DIR [-Psize=1440x900] [-Pscale=1]` runs the real app
with no window and its own data folder. It reads a command a line from `DIR/in` (`tap X Y`,
`key NAME`, `shot NAME`, `size W H`, `wait MS`, `quit`; the whole list is at the top of
`Live.kt`) and writes pictures and its page to `DIR`. `-Plocal` talks to the local servers
on 127.0.0.1 (`-Plocal=API,PITCH,SITE` for other ports, when another session holds the usual
ones); without it the app is offline. It never talks to the live game.

## Implementation and saves

* `engine`, `pitch`, `renderer`, `input` and `ui` each build for Android and
  the desktop JVM. `commonMain` holds portable code and the Vault contract.
  Both targets compile `src/shared/kotlin` where the code also needs JVM APIs
  such as org.json, JNI, OkHttp or java.time. Platform code lives in
  `androidMain` and `desktopMain`. See [Porting](PORTING.md) for Android.
* `engine/src/main/cpp` is the only copy of CLua, CMusl and the JNI bridge.
  Both builds disable FP contraction and compiler math builtins. On desktop
  the bridge selects the C locale on the calling thread for the duration
  of each call (`uselocale`, or a per-thread CRT locale on Windows). This
  keeps decimal formatting and snapshot key order stable without changing
  the rest of the JVM.
* Windows is LLP64, where `long` is 32 bits. The vendored musl's
  `alltypes.h` assumes LP64, so CMake derives a copy with `long long` for
  its 64-bit types; `musl_check.c` fails the build if they are not 64 bits.
  Lua's `luaconf.h` would switch itself to C89 on `_WIN32`, which computes
  `math.log(x, 2)` differently; `windows_lua.h` keeps it C99 and
  `lua_check.c` fails the build otherwise. Without POSIX, `io.popen` and
  `os.tmpname` fall back to ISO C; the engine uses neither. Lua's errors
  call `_setjmp` with no frame there, so `longjmp` jumps back without an
  unwind as on macOS and Linux: `-fno-builtin` stops clang supplying the
  frame itself (`ErrorTest`).
* `renderer` shares projection, scene art, Session and TimedThrow. The
  drawing adapters use Android Canvas and org.jetbrains.skia.Canvas. A
  frame advances animation and sliced playback. TimedThrow uses the event
  timestamps, subtracting measured delay from POWER and RELEASE separately.
* `desktop` owns the Compose window. The input adapters translate AWT event
  times and SDL3 nanosecond event timestamps to the monotonic game clock.
  SDL owns gamepads only. Slots are opened on arrival and dropped on removal.
  Android uses key and motion event times, including historical axis samples.
* `ui` shares the Compose components, focus outline and action handling.
  The desktop host combines them with the landscape board, menus, display
  settings and guest lobby. The thin Android host is `app`.

Local data lives in `~/Library/Application Support/Throwing Wood` on macOS,
`$XDG_DATA_HOME/Throwing Wood` on Linux, defaulting to
`~/.local/share/Throwing Wood`, and `%LOCALAPPDATA%\Throwing Wood` on
Windows. Preferences and the Backyard checkpoint are
written to a sibling temporary file, flushed and atomically renamed. Resume
checks the engine version and snapshot hash. Completing the game removes
the checkpoint.

**Keys** (the guest member id and key for each pitch) live in the
operating system's secret store: generic password
items named *Throwing Wood* in the login Keychain on macOS, generic
credentials *Throwing Wood/…* in Credential Manager on Windows, and the
Secret Service (GNOME Keyring, KWallet) over D-Bus on Linux. Each item is
named by the SHA-256 of its key. The stores are reached through
[JNA](https://github.com/java-native-access/jna), the only dependency they
need. The store is used only after a probe item is written, read
and deleted within five seconds. On macOS a new Java runtime may ask once
to use the items an earlier one made.

With no store (Linux without a Secret Service, a headless box or CI, a
locked Keychain over SSH) keys stay in owner-only files (0600, or an
owner-only ACL on Windows) in `guests/`, and the app says so once on
standard error. `-Dthrowingwood.keyring=off` chooses the files; the desktop
tests use it so that no game under test touches a player's store. The first
run with a store moves the files of earlier builds into it and deletes
them. A store failure never drops or replaces a key: a value the store
refuses waits in `<hash>.pending` and wins later, a refused deletion leaves
`<hash>.deleted` hiding the stored value, a key the store cannot read is
answered from memory for that run, and a member id made while the store was
missing gives way to the stored original when it returns.

### Local account experiment

With the loopback services below, run `./gradlew :desktop:run --args=--local-accounts`.
Sign in from Home with the email code from the local API. A signed-in pitch uses
the same transport for the player's card. Sign out from Account. This development
session lives in memory and cannot load a production cookie. The default build
remains offline and the guest option stays available. Steam buttons appear only
when a ticket provider is supplied. See [Steam sign-in](STEAM.md#one-player).

Use [Local Baseball pitches](ENGINES.md#local-baseball-pitches) to run a 4.1
game with a friend or watch from another account.

Run the local web preview on 127.0.0.1 port 4322 with the emote assets available.
Account opens the Locker, Shop and Badges. The menu also opens the picker during
play. Page Up and Page Down or LB and RB turn its pages. Use Watch to join as
a spectator. Settings controls emote sounds and reduced motion. A local Backyard
or practice reaction stays on this device. The signed-in player who started a
Backyard match owns its result. Pending results survive a restart for up to a day.
Only the API pays chips, for both device and pitch matches.

The default build makes no network requests. The local account build reads the
same public files as Android, with its own art cache and session. Run
`./gradlew :desktop:test --tests '*CollectionTest'` for a loopback publication,
a stale sound index, an offline restart, a new badge, account switching, match
credit and card renewal for a player and a watcher. This does not exercise
Steamworks or a production account.

### Local guest experiment

With the loopback services described in [Local multiplayer](PORTING.md#local-multiplayer),
expose HTTP on 127.0.0.1 port 8798 and the socket on port 8797. The Android
emulator's port reversal applies only to the emulator. Run

```sh
./gradlew :desktop:run --args=--local-pitches
```

Use **Play a friend** to make a Quick Pitch or join by code. Choose a side
and let the host start. This path uses the shared pitch client as a guest
and has no sign-in. It is limited to loopback. The socket tests use a local mock
to check reconnect and pass turns between two independent guest engines.

### Pointed at production

Every build plays on loopback or not at all unless it is started with
`--production`, which points it at throwingwood.com (`Endpoints.production`).
No test or packaged image passes it. Only such a build:

* counts, with the platform `Steam macOS arm64`, `Steam Windows x64` or
  `Steam Linux x64` (Counts.kt `steamPlatform`), as Android's builds do;
* reports its own errors with `client: "steam"` (the api's `steam` front) and the
  computer's `os`, `mac`, `windows` or `linux` (Counts.kt `steamOs`), within the same
  caps and behind `features.errorReports`;
* obeys versions.json's `features` switches and its `steam` block:

```json
"steam": { "appStore": "3.3.0", "onlinePlay": "3.3.0", "supported": null }
```

`appStore` is the newest version on Steam and `onlinePlay` the oldest that may
play online, or null for no floor. Unlike Android's block, a missing file, a
missing block, a missing `onlinePlay` or a value the build cannot read keeps it
offline ("Online play is temporarily unavailable."), and so does a floor above
`appStore`, which leaves nothing to update to. A build below a floor Steam can
meet shows "Update to play online.". The `pitches` switch applies after the
floor, as on Android. Loopback builds ignore the floor and the switch.
`supported` is not read: a Steam build is never shut out of offline play.

The web serves this block since throwingwood-web e7c02590 (2026-12-21).
`SteamFloorTest` holds the production path to a recorded copy of
throwingwood.com/versions.json (`desktop/src/test/resources/versions-steam.json`):
the block's names, this build online, an older one asked to update, and the
file without the block keeping it offline. Re-record it when the web changes the
block.

## Verify

```sh
python3 scripts/vendor.py check
./gradlew :engine:desktopTest
./gradlew :input:desktopTest :desktop:test
scripts/check-desktop-native
```

The plain JVM engine tests load the host JNI library. They run the Apple
math probe, every carried engine's golden matches as Android does (4.1's 35
matches), and a locale regression, and raise Lua errors through the bridge. Keep the
expected results intact. These tests need no SDL. CI runs them on macOS,
Linux and Windows; the hashes are the same on all three. The Mac jobs mostly run after a
pull request merges (docs/PORTING.md "The Macs run after the merge").

`scripts/check-desktop-native` fails if `kubb` or `gamepads` imports the
platform's maths (libSystem on macOS, libm on Linux, the UCRT on Windows):
`nm` on macOS and Linux, `llvm-objdump` or `dumpbin` on Windows. CI runs it
after the build on each OS. `scripts/check-native` does the same for the
Android libraries.

The other tests exercise input timing, lag correction, all nine scenes, bot
play, finishing a Backyard match, restoring saves, guest reconnect and file
permissions. WindowTest drives the Compose content offscreen with mouse and
keyboard events and an SDL virtual gamepad: Start on Home, the lobby, the
end card and the pitch menu; a held d-pad and left stick repeating; and a
penalty kubb moved with the stick and the arrows, then confirmed with A.
VaultTest moves keys from files into a fake store and checks the fallback,
and on macOS writes, reads and deletes items under a separate *Throwing
Wood Test* service. See `desktop/build/review/` for
1280 × 800 and 1280 × 720 PNGs. CI publishes the captures for each OS.

## After 4.0

* A Feedback page, as Android has in its menu: the desktop app has no way to
  send feedback. It posts `feedback()` (`pitch`), which names the game mode.

## Before Steam

* Test real pads, hotplug, display lag and fullscreen on a PC, a Steam Deck
  and a docked TV. The virtual pad checks the SDL event path only.
* Play a full guest match against the development pitch server; the socket
  tests cover reconnect and turns against a local mock only.
* The board's camera during a penalty placement is the thrower's view, so a
  kubb placed near the near baseline sits at the bottom edge of the window.
  The web frames the placement with its own camera (`punishCamera`).
* Aim on the sticks is stepped (one 0.05 nudge per repeat); the web's sticks
  aim and stand continuously by how far they are pushed.
* Check the Secret Service on a Linux desktop and the Deck. CI exercises
  the macOS Keychain and the Windows Credential Manager only.
* Signing and notarization: a Developer ID for the macOS app (signed with
  the hardened runtime, then notarized and stapled) and a code-signing
  certificate for the Windows executable and DLLs. The images are unsigned
  until those exist.
* Depots and the Steamworks layer ([STEAM.md](STEAM.md)).
* The Linux image is built on Ubuntu 24.04, newer than the Steam Linux
  Runtime the Deck runs games in; build it inside the Steam Runtime's SDK
  container (sniper) before it ships there.

## Engine inventory

The desktop app version comes from Android’s versionName. Each match records
its own engine. Before writing an artifact receipt, scripts/artifact.py compares
the exact set of packaged Lua files, manifests and licenses against the vendor
inventory. The receipt includes every engine tag and manifest digest. The same
check runs on Android APK and AAB files.
