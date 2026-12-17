# Throwing Wood for Android

Kubb: Throwing Wood for Android phones and tablets. Kubb is the Swedish lawn game of
throwing wooden batons at wooden blocks. Throwing Wood began on the Playdate, plays in a
browser at [throwingwood.com](https://throwingwood.com) and on iPhone, iPad, Apple TV and
Apple Vision Pro. This will be the Android version, a port of the
[iPhone app](https://github.com/jthingelstad/throwingwood-ios).

**Status: not started.** This repository holds the plan and the rules for the port. There
is no app here yet.

- [docs/PORTING.md](docs/PORTING.md): what the port has to carry over and the open
  questions to settle before the first line of code.
- [AGENTS.md](AGENTS.md): the working rules for this repository.

## The game

The game itself is [kubb-engine](https://github.com/jthingelstad/kubb-engine), the Lua
rules, physics and session every Throwing Wood client runs. The Android app will run a
tagged release of it, byte for byte, with the same Lua and math library as the web so a
match on an Android phone, an iPhone and a browser is the same match.

## License

MIT. See [LICENSE](LICENSE).
