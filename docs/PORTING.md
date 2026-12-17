# Porting the iPhone app to Android

The plan, before any code. The iPhone app
([throwingwood-ios](https://github.com/jthingelstad/throwingwood-ios)) is the model; the
web is the reference for words, numbers, layout and protocol.

## What has to carry over

- **The engine, bit for bit.** The iPhone app embeds Lua 5.4.5 (lua/lua at `be908a7d`,
  wasmoon 1.16's Lua) and musl 1.2.5's math with every libm name renamed, built with
  `-ffp-contract=off -fno-builtin`. Android does the same through the NDK: the same C
  sources and config (throwingwood-ios `ThrowingWoodKit/Sources/CLua` and `CMusl`), built
  with CMake, called from Kotlin over JNI. The golden matches and the maths probe are the
  proof (throwingwood-ios docs/ENGINES.md).
- **Two engines**: this release's and the previous release's, as on Apple.
- **The pitch client**: the WebSocket protocol in the web repo's
  `backend/pitch-server/PROTOCOL.md` and the api in `backend/api/API.md`.
- **The renderer and the throw**: the timed throw with slides, scenes, sound and haptics,
  following the web.
- **Accounts, chips, emotes, badges and tags**, as 3.x has them.
- **The version label**: `<app version> (<engine version>)`, one number when they match.

## Open questions (Jamie's calls)

- Kotlin with Jetpack Compose, the likely choice, or something else.
- Minimum Android version and which devices to test on.
- What ships first: solo and practice, then online, as the iPhone did?
- Where it is built and tested: Otto has no Android SDK yet; a cloud environment or
  GitHub Actions can run Gradle and an emulator.
- Google Play: account, package name, closed testing track.
