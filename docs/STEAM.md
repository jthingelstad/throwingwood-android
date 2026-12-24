# Throwing Wood on Steam

The Steam build is the desktop app (`desktop/`, [DESKTOP.md](DESKTOP.md)) with Steam's
parts. The inputs follow the workstream's INPUTS.md: Steam Input with two action
sets (call 9), and Steam Input as the only rebinding (call 8).

## What is here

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

## The bridge

`desktop/src/main/cpp` is the native side. `steam_port.h` lists the few things the game
asks of Steam, in our own words; `steam_sdk.cpp` answers them with the SDK's flat C API and
`desktop/src/test/cpp/steam_stub.c` with a script. `steam_jni.c` sits on top of either, so
CI tests the same JNI and Kotlin code that ships, without the SDK. `Steam.kt` is the Kotlin side.

The app looks for `steambridge` on its library path at start. With none (CI's images and any
build made without the SDK), with no Steam client running, or with a bridge that will not
load, it says so once at most on standard error and is the plain desktop game.

### Steam Input

`SteamInput.kt` reads the actions of the set the game is in: `game` on the pitch, in playback
and in the latency check, `menus` everywhere else. Each action goes on as the controller press
it stands for, so the game treats it as it does an SDL one. Some details:

- **SDL is the fallback.** While Steam has a controller and has loaded our actions, SDL's
  presses are left out, since Steam shows the game a virtual pad too. With no Steam pad, or
  no actions file, SDL reads the controllers as before. The one case to know: with one pad on
  Steam Input and a second one opted out of it, the second does nothing.
- **A held button does not cross sets.** The A that chose Practice throws only after it has
  been let go. A direction held across the change stops repeating.
- **Time.** Steam gives a state, not an event time, so a press carries the time it was read,
  at most one poll (4 ms) or one slow frame late. SDL's pads are polled on the same thread.
- **Labels and pictures** follow the player's own bindings, asked again each second. The
  hints draw Steam's picture of the control. The THROW button and How to throw write its
  label (A, R2, R4). The Deck's are `Source.STEAM_DECK`. The D-pad is always written out.

### Tickets

`SteamWebTickets.kt` is the `SteamTickets` of a running client: it asks with
`GetAuthTicketForWebApi` for the service named, waits up to 20 seconds for the answer and
cancels every ticket with `CancelAuthTicket`, used or not. Nothing stores or logs one.

It is **off**: `steamUser` hands it to the game only in the loopback account build
(`--local-accounts`). The plain build and `--production` have no Steam sign-in, whether
Steam runs or not, and the server's `social.steamPair` switch is untouched.

### The actions file

In development Steam reads the actions from its own folder, by App ID: copy
`desktop/steam/game_actions.vdf` to `controller_config/game_actions_<App ID>.vdf`, making
the folder if there is none, and restart Steam. The folder is in

- macOS: `~/Library/Application Support/Steam/Steam.AppBundle/Steam/Contents/MacOS/`
- Windows: `C:\Program Files (x86)\Steam\`
- Linux and the Deck: `~/.steam/steam/`

### Build the bridge

Get the Steamworks SDK from the partner site and unpack it outside this repository. Then
name the folder that holds `public/` and `redistributable_bin/`:

```sh
./gradlew :desktop:run -PsteamworksSdk=/path/to/sdk
./gradlew :desktop:packageAppImage -PsteamworksSdk=/path/to/sdk -PsteamAppId=<App ID>
```

`STEAMWORKS_SDK` in the environment or `steamworksSdk=` in `~/.gradle/gradle.properties`
does the same. The image then holds `steambridge` and Valve's `steam_api` library beside the
other native libraries, and `scripts/check-app-image` says `Steam bridge for app <App ID>`.
`steamAppId` goes in a depot's image only: with it, a copy opened outside Steam asks Steam
to start the game instead (`SteamAPI_RestartAppIfNecessary`) and leaves.

The bridge is written for SDK 1.65. The flat API carries versions in its accessors' names
(`SteamAPI_SteamUser_v023`), so a newer SDK may need those names changed in `steam_sdk.cpp`.

**Nothing of the SDK may enter this repository**, not a header, a library or a pasted
declaration: it is public and Valve's license forbids it. `scripts/check-no-steamworks`
fails CI if git tracks any. An image built with the SDK is for a depot, never for a public
release or a CI artifact.

## One player

Email and Steam use the same account ID, normal app session and active-device rules.
The Mac App Store client can sign into that player with email. The server owns
linking (web repository, `backend/api/API.md`, Steam sign-in).

1. With a ticket provider present, Sign in with Steam asks for a fresh ticket
   addressed to `throwingwood` and sends it to `account/steam`. The ticket is
   cancelled on success or failure. If unlinked with `social.steamPair` on,
   show the phone flow below. Email stays available without pairing.
2. Alternatively, verify the email code on this desktop. Choose Link Steam on the account page
   within ten minutes. The app sends the confirmed account ID and a different
   ticket to `account/steam/link`. A collision leaves both players intact.
3. Sign out and sign in through Steam. Check the same player ID, card and saved
   account data. Sign out everywhere must invalidate both kinds of session.

The desktop asks for an existing player first. After email proof only a
separate Create player action can use the one-time proof to make a new one.

### Link with a phone

The [pairing API](https://github.com/jthingelstad/throwingwood-web/blob/main/backend/api/API.md#pair-steam-with-a-phone)
issues a ten-minute code and a separate polling secret. ZXing draws the QR
locally. Only the prefixed code goes in the fragment of the play site's
`/steam/` URL. Enter it there or in the Apple app without a camera. The
desktop polls at the server interval, backs off on throttling and stops
on expiry or leaving the screen. Compare the player name, tag and Steam user
before choosing Link Steam. Cancel discards the request. Completion and
sign-in take separate new tickets. A lost completion response uses the same
sign-in check. The approved tag must match before saving a cookie.

`SteamPlayers.select` replaces the window's game on the UI thread. At host
integration, call it on every user change and pass null on logout. Use the
authenticated Steam ID even on a shared game. The user and endpoints scope
the vault keys, queued games, saves, preferences and cache. Retiring the old
transport rejects outstanding replies. Plain desktop keeps its in-memory login.

Run `./gradlew :desktop:test --tests '*Steam*Test'` with no SDK. The tests
decode the rendered QR, use controller input for confirmation and switch
players on the same machine. For a local ticket double use
`./gradlew :desktop:run --args=--local-steam` with a loopback account server
accepting simulated tickets and a local versions file enabling steamPair.
It uses the debug endpoints only. Never point a test at a live provider.
The private beta still requires the App ID.

## The depots

One depot per OS, each the contents of `desktop/build/depot/<os>/`. **CI's images are not
depots**: they have no Steam bridge, and cannot have one, since anyone can download this
public repository's artifacts and those must not hold Valve's library. Build each depot on
its own OS with the SDK and the App ID ("Build the bridge"), or in a private pipeline, and
keep it as a `tar.gz`, which keeps the files' permissions:

```text
macOS                         Windows                  Linux
Throwing Wood.app/            Throwing Wood.exe        bin/Throwing Wood
game_actions.vdf              app/  runtime/           lib/app/  lib/runtime/
licenses/                     game_actions.vdf         game_actions.vdf
                              licenses/                licenses/
```

`game_actions.vdf` is not what Steam reads from a depot: the action manifest is still to
come (step 4 below). No installer, no redistributables: the Java runtime is inside the
image. The launch options to set: macOS `Throwing Wood.app`, Windows
`Throwing Wood.exe`, Linux `bin/Throwing Wood`.

What Jamie does in the partner site, once the App ID exists: create the three depots (one
per OS) and their launch options as above; upload a build of the three (SteamPipe, with
`steamcmd` or the ContentBuilder); set it live on a beta branch to test on a Mac, a PC
and the Deck; and, before the macOS and Windows depots go to players, sign and notarize
them (DESKTOP.md "Before Steam").

## What needs the SDK and the App ID

Built and tested against the scripted client only: everything under "The bridge". Left to do:

1. **The Steamworks layer** is built (above). With the App ID, package the depots'
   images with `-PsteamAppId`. Its SDK half has been compiled and loaded on macOS only:
   build it on Windows and Linux before their depots.
2. **Try Steam Input for real**, first with a pad on a computer, then on a Deck: every
   action in both sets, a rebinding, a pad unplugged in play, and the pictures in the hints.
   The scripted client cannot show Steam's own timing, so check that A on Practice opens the
   pitch without starting a throw.
3. **The default bindings**, which need the App ID and a Mac, PC or Deck signed in to Steam.
   With the actions file in place for that App ID ("The actions file" above), make the
   layouts in Steam: our controller map, with A and the right trigger both on `throw`. One
   each for the Deck, Xbox, PlayStation and Switch pads. Export them and dump each with
   `steam://dumpcontrollerconfig?appid=<App ID>`.
4. **The action manifest.** A shipped game is not read from `game_actions.vdf`. Steam wants
   an [Action Manifest](https://partner.steamgames.com/doc/features/steam_controller/action_manifest_file):
   the same actions under the top key `Action Manifest`, with a `configurations` block naming
   each exported layout by a path beside it. Add it and the layouts to `desktop/steam/`,
   have `packageAppImage` copy them, and extend `SteamActionsTest` to it. Then, on the
   partner site, set Steam Input to "Custom Configuration (Bundled with game)" with the
   manifest's path in the depot. That setting is Jamie's.
5. **Sign in with Steam.** The client side is built (`SteamWebTickets`, "Tickets" above) and
   off. Left: the App ID and the publisher Web API key on the server (the key goes in AWS
   Secrets Manager and 1Password, never in the game or this repository), production handed
   the Steam user in `steamUser`, and both paths of "One player" checked with real players in
   a private beta.

### Try it with Valve's sample App ID

App ID 480 is Valve's own sample. It shows the connection, the overlay and Steam Input
without ours. It needs a person signed in to Steam, so nobody has done it yet:

1. Start Steam and sign in.
2. Build with the SDK: `./gradlew :desktop:assemble -PsteamworksSdk=/path/to/sdk`.
3. Write `480` alone in `desktop/steam_appid.txt` (gitignored, never shipped).
4. Copy `desktop/steam/game_actions.vdf` to `controller_config/game_actions_480.vdf` in
   Steam's folder ("The actions file" above) and restart Steam.
5. Connect a pad, and turn Steam Input on for it in Steam's controller settings.
6. Run `./gradlew :desktop:run -PsteamworksSdk=/path/to/sdk`. "Steam is off" on standard
   error means it did not connect, with the reason. Steam should show you in Spacewar.
7. In Steam's overlay, or its controller settings for Spacewar, bind the actions of
   "Playing" and "Menus". Until they are bound the pad does nothing in the game.
8. Play a Practice throw with the pad: Home, Practice, THROW, POWER, RELEASE. Check that the
   hints show the pad's own buttons, and that they change after a rebinding.
9. Quit, then delete `desktop/steam_appid.txt` and `game_actions_480.vdf`.

## Not ours to do

The store page, depots and builds, the price, release dates and the Steam Deck review are
Jamie's, in the partner site.

## Depot receipts

For the images without Steam, the manual full workflow builds all three app images and
runs their own launcher checks before archiving them. Keep the JSON receipt beside
each tarball. Compare all three commits, versions and engine tags and verify the
archive hashes before staging a depot. On a final signed build repeat the self-check
and make a fresh receipt with `python3 scripts/artifact.py steam-linux throwing-wood-
linux.tar.gz` (or the matching windows or macos names). CI has no Steam publisher
credentials. A passing image check does not verify the real Steam client, Steam
Runtime or Deck.
