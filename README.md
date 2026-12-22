# Kubb: Throwing Wood for Android and desktop

Play the Swedish lawn game on Android or in a desktop window. Throw batons, clear the
other side’s kubbs and knock over the king last. The [iPhone app](https://github.com/jthingelstad/throwingwood-apple)
is the design reference. The [web game](https://play.throwingwood.com) defines the online protocol.

The Kotlin Multiplatform project runs the tagged
[kubb-engine](https://github.com/jthingelstad/kubb-engine) 3.3.3 release directly, with 3.2 beside it for pitches with older apps.
There is no Play distribution yet.

## Try it on desktop

Play Practice or a Backyard match against a bot with mouse and keyboard
or an SDL3 gamepad. See [Desktop](docs/DESKTOP.md) for the JDK 21 build,
controls, screenshots and test coverage on macOS, Linux and Windows.

## Try it on an Android phone

You need Android 10 or later and a 64-bit device. If you have a test APK,
open the file from Downloads. For a public preview, check the
[GitHub Releases page](https://github.com/jthingelstad/throwingwood-kotlin/releases)
for a signed `.apk` under **Assets**. The code archives and Play bundle
cannot be installed directly. No computer or Play account is required.

1. Open the APK only if you trust its source. If prompted, tap **Settings**
   and allow the app that opened it to install unknown apps.
2. Tap **Install**. Turn that permission back off in **Settings → Apps →
   Special app access → Install unknown apps**. Keep Play Protect on.
   If you see a security block, stop and report the message.
3. Open **Throwing Wood Test** or **Throwing Wood Preview**. Start with
   **Practice** or tap **Play** for a Backyard game. Both work offline
   without an account. On a physical phone, online features use live services.

For feedback, include your phone model, Android version and the build number
in Settings. Preview, Test and Play have separate saves. GitHub updates
are manual. See [tester builds](docs/PREVIEW.md) for the differences.

## Build for Android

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
sound samples include their own notices under the modules’ source directories. Every
package carries `third-party-notices.txt`, the licences of everything it bundles.
