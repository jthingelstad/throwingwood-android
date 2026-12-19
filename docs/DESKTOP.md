# Throwing Wood on desktop

Run the game from source on macOS arm64 or Linux x64. Home opens offline.
Choose **Practice** for batons or kubbs, or **Play** for a Backyard match
against a bot. **Change** opens the scene, team and match options.
**Resume** restores the last Backyard checkpoint.

[Home](desktop/home.png) · [Power during a throw](desktop/throw.png) ·
[Gamepad focus](desktop/focus.png) — 1280 × 800 captures of the Compose content.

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
`CMAKE_PREFIX_PATH`. The [Linux CI job](../.github/workflows/desktop.yml)
uses SDL 3.2.22. A graphical session is needed to open the window.

From the repository root on either platform, run

```sh
./gradlew :desktop:assemble
./gradlew :desktop:run
```

**F11** or **Alt+Enter** switches between the window and fullscreen. Settings
also has a fullscreen toggle. Losing focus cancels a swing. Close the window
to quit. No Steam client, sign-in or server is required.

## Controls

The [binding table](../input/src/commonMain/kotlin/com/throwingwood/input/Actions.kt)
implements the touch, mouse and keyboard, and controller columns of the
December 19 input plan (`INPUTS.md`). It resolves a physical input in the
context of the pitch, playback or a menu. The same Throw action advances
**THROW → POWER → RELEASE**. Set power at the white stripes and release at
the gold mark. A held throw button cannot supply a second tap.

| Action | Mouse and keyboard | Gamepad, Xbox positions |
| --- | --- | --- |
| Throw | Click the pitch, Space or Enter | A or right trigger |
| Aim | Arrows | Left stick, LB/RB step between kubbs |
| Stand | W A S D | Right stick |
| Plan | R/F for arc, Q/E for tilt or spin | D-pad up/down picks the row, left/right changes it |
| Skip playback or a bot turn | Space | A |
| Back | Esc | B |
| Menu on the pitch | Esc | Start/Menu |
| View | V | Y |
| Move focus | Tab or arrows | D-pad or left stick |
| Select | Enter or Space | A |
| Next / previous | Page Up / Page Down | RB / LB |

The last device used determines the prompts. PlayStation and Switch pads
show their own labels at the same physical positions. Touch uses the existing
Android tray and gestures. There is no rebinding screen.

The latency check appears on Home after gamepad use or in fullscreen. It is
always available under Settings. Tap when the ring crosses the gold line.
The check uses the median of the last six valid offsets across eight sweeps,
warns about uneven samples and limits the correction to 0–250 ms. Accept the
result to save it. Repeat after changing displays or docking.

## Implementation and saves

* `engine`, `pitch`, `renderer`, `input` and `ui` each build for Android and
  the desktop JVM. `commonMain` holds portable code and the Vault contract.
  Both targets compile `src/shared/kotlin` where the code also needs JVM APIs
  such as org.json, JNI, OkHttp or java.time. Platform code lives in
  `androidMain` and `desktopMain`. See [Porting](PORTING.md) for Android.
* `engine/src/main/cpp` is the only copy of CLua, CMusl and the JNI bridge.
  Both builds disable FP contraction and compiler math builtins. On desktop
  the bridge selects the C locale on the calling thread for the duration
  of each call. This keeps decimal formatting and snapshot key order stable
  without changing the rest of the JVM.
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

Local data lives in `~/Library/Application Support/Throwing Wood` on macOS
and `$XDG_DATA_HOME/Throwing Wood` on Linux, defaulting to
`~/.local/share/Throwing Wood`. Preferences and the Backyard checkpoint are
written to a sibling temporary file, flushed and atomically renamed. Resume
checks the engine version and snapshot hash. Completing the game removes
the checkpoint.

**Interim guest storage** uses plaintext owner-only files (0600) in
`guests/`. The desktop Vault requires POSIX permissions. Replace it with
platform credential storage before distributing an online build.

### Local guest experiment

With the loopback services described in [Local multiplayer](PORTING.md#local-multiplayer),
expose HTTP on 127.0.0.1 port 8798 and the socket on port 8797. The Android
emulator's port reversal applies only to the emulator. Run

```sh
./gradlew :desktop:run --args=--local-pitches
```

Use **Play a friend** to make a Quick Pitch or join by code. Choose a side
and let the host start. This path uses the existing pitch client as a guest
and has no sign-in. It is limited to loopback. The socket tests use a local mock
to check reconnect and pass turns between two independent guest engines.
A full match against the development server remains to be checked.

## Verify

```sh
python3 scripts/vendor.py check
./gradlew :engine:desktopTest
./gradlew :input:desktopTest :desktop:test
```

The plain JVM engine tests load the host JNI library. They run the Apple
math probe, the same 32 golden matches (1,150 actions) as Android, and a
locale regression. Keep the expected results intact. These tests need no SDL.

The other tests exercise input timing, lag correction, all nine scenes, bot
play, finishing a Backyard match, restoring saves, guest reconnect and file
permissions. WindowTest drives the Compose content offscreen with mouse and
keyboard events and an SDL virtual gamepad. See `desktop/build/review/` for
1280 × 800 and 1280 × 720 PNGs. CI publishes the captures for each OS.

## Before Steam

* Test real pads, hotplug, display lag and fullscreen on a PC, a Steam Deck
  and a docked TV. The virtual pad checks the SDL event path only.
* Resolve open input questions about penalty placement, focus during play,
  stick repeat and page order. The current build can confirm the engine's
  proposed penalty position.
* Windows x64 clang stopped in Lua's POSIX code at the missing
  `sys/wait.h`. The Windows probe and goldens have yet to run.
* Steam Input game and menu action sets, Steamworks integration, packaging,
  signing and distribution are future work.
