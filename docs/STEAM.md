# Throwing Wood on Steam

The Steam build is the desktop app (`desktop/`, [DESKTOP.md](DESKTOP.md)) with Steam's
parts added. The inputs follow the workstream's INPUTS.md: Steam Input with two action
sets (call 9), and Steam Input as the only rebinding (call 8).

## Built

- **The action sets.** [`desktop/steam/game_actions.vdf`](../desktop/steam/game_actions.vdf)
  is the In-Game Actions file Steam reads: the `game` set (throw, aim, where you stand, the
  bumpers' previous and next kubb, the plan on the D-pad, view, back, menu) and the `menus`
  set (the left stick, which moves a penalty kubb being placed; up, down, left, right, select,
  back, menu, previous, next). `SteamActions`
  (`input/`) names the same actions, each standing for one control of the controller map,
  so a Steam press goes through the binding table an SDL press does: A throws on the
  pitch, skips a throw playing and selects in a menu. `SteamActionsTest` holds the file,
  the table and the controller map together; change all three in one pull request.

- **The app images.** `./gradlew :desktop:packageAppImage` builds what a depot holds,
  one per OS, and CI builds and self-checks all three ([DESKTOP.md](DESKTOP.md#the-packaged-app)).

## The depots

One depot per OS, each the contents of `desktop/build/depot/<os>/` from that OS's CI
artifact (`app-image-<runner>`, a `tar.gz` that keeps the files' permissions):

```text
macOS                         Windows                  Linux
Throwing Wood.app/            Throwing Wood.exe        bin/Throwing Wood
game_actions.vdf              app/  runtime/           lib/app/  lib/runtime/
licenses/                     game_actions.vdf         game_actions.vdf
                              licenses/                licenses/
```

At depot time `game_actions.vdf` is renamed `game_actions_<App ID>.vdf` (step 3 below);
nothing else changes. No installer, no redistributables: the Java runtime is inside the
image. The launch options to set: macOS `Throwing Wood.app`, Windows
`Throwing Wood.exe`, Linux `bin/Throwing Wood`.

What Jamie does in the partner site, once the App ID exists: create the three depots (one
per OS) and their launch options as above; upload a build of the three (SteamPipe, with
`steamcmd` or the ContentBuilder); set it live on a beta branch to test on a Mac, a PC
and the Deck; and, before the macOS and Windows depots go to players, sign and notarize
them (DESKTOP.md "Before Steam").

## Waiting on the SDK and the App ID

Nothing here reads Steam yet. Once the Steamworks SDK and the App ID exist:

1. **The Steamworks layer.** A small native bridge to `steam_api` (the flat C API), built
   by the same CMake as the engine and the pads, and loaded only when Steam started the
   game. Without Steam (CI, a plain desktop build) the game runs as today on SDL3.
   `SteamAPI_RestartAppIfNecessary` sends a copy started outside Steam back through it.
   Valve's redistributables (`steam_api64.dll`, `libsteam_api.so`, `libsteam_api.dylib`)
   ship in the depot, never in this repository: the SDK's license does not allow them in
   a public one. CI builds and tests the bridge against a stub with the same symbols.
2. **Steam Input.** Init, activate `game` or `menus` as the screen's context changes
   (`SteamActions.setFor`), and read the actions each frame into `SteamActions.press`.
   While Steam Input is on, SDL3 leaves the pads alone. Glyphs come from Steam
   (`GetGlyphPNGForActionOrigin`), so a Deck shows its own buttons.
3. **The file's name.** Steam reads `game_actions_<App ID>.vdf` from the game's folder;
   the depot step renames it. `steam_appid.txt` is for development only and is never
   shipped.
4. **The default bindings.** The controller map is the default: in the Steamworks
   partner site, Steam Input, a "Gamepad" template set from this file, with A and the
   right trigger both on `throw`. Publishing it is Jamie's (it is the store's setting).
5. **Sign in with Steam** into a Throwing Wood account: the client asks Steam for a web
   API ticket (`GetAuthTicketForWebApi`, identity `throwingwood`) and sends it to the
   api, which checks it with Valve (`ISteamUserAuth/AuthenticateUserTicket`). That check
   needs a publisher Web API key: a secret Jamie adds to the api's runtime secret. The
   api change goes in `throwingwood-web` first (API.md), as the web is the reference.

## Not ours to do

The store page, depots and builds, the price, release dates and the Steam Deck review are
Jamie's, in the partner site.

## Depot receipts

The manual full workflow builds all three app images and runs their own launcher
checks before archiving them. Keep the JSON receipt beside each tarball. Compare
all three commits, versions and engine tags and verify the archive hashes before
staging a depot. On a final signed build repeat the self-check and make a fresh
receipt with `python3 scripts/artifact.py steam-linux throwing-wood-linux.tar.gz`
(or the matching windows or macos names). CI has no Steam publisher credentials.
A passing image check does not verify the real Steam client, Steam Runtime or Deck.
