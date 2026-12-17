# Kubb: Throwing Wood for Android

Play the Swedish lawn game on Android phones and tablets. Throw batons, clear the
other side’s kubbs and knock over the king last. The [iPhone app](https://github.com/jthingelstad/throwingwood-ios)
is the design reference. The [web game](https://play.throwingwood.com) defines the online protocol.

This is the first Android development build, version 3.2.0. It runs the tagged
[kubb-engine](https://github.com/jthingelstad/kubb-engine) release directly.
There is no Play distribution yet.

## Run the game

Use JDK 21 with Android SDK 36, NDK 30.0.16248370 and CMake 4.1.2.
Open the project in Android Studio or run the following commands.

```sh
python3 scripts/vendor.py check
./gradlew :app:assembleDebug :app:bundleRelease
scripts/check-native
```

The debug APK is in `app/build/outputs/apk/debug/`. Practice and Backyard work
offline. Debug connections stay on loopback. See [Porting and testing](docs/PORTING.md)
for local account and pitch services, verification, limitations and release setup.

## License

[MIT](LICENSE). The vendored engine, Lua, musl, Apple and web artwork, fonts and
sound samples include their own notices under the modules’ source directories.
