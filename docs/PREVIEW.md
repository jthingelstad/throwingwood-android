# Tester APKs

One APK covers 64-bit ARM and x86 Android 10+ devices. Use the SDK and JDK
in [Porting and testing](PORTING.md). Each package has its own device data.
Increasing the version code and signing with the same certificate lets an
update keep that data. Switching rows means a fresh install.

| Use | Package | Signing |
| --- | --- | --- |
| Development | `com.throwingwood.app.debug` | SDK debug certificate, loopback only |
| Private smoke test | `com.throwingwood.app.selfbuilt` | This machine's SDK debug certificate |
| GitHub Preview | `com.throwingwood.app.preview` | Dedicated Preview certificate |
| Google Play | `com.throwingwood.app` | Separate Play process |

Test and Preview use release libraries with debugging disabled. They talk
to the real services on a phone, including the normal anonymous action
counts. They do not request the Play beta bonus or include Firebase credentials.
Pitch and tag links on play.throwingwood.com and throwingwood.com open
Preview from Preview 3 on: the site's `/.well-known/assetlinks.json` names
`com.throwingwood.app.preview` with the Preview certificate. Test is
debug-signed and keeps opening them in the browser. Push notifications are
outside this preview. On the
emulator the game selects loopback. Use offline play for installation checks.
Use the debug variant for the local HTTP and WebSocket integration suite.

## Make a private test copy

```sh
./gradlew :app:assembleSelfBuilt
scripts/check-apk selfBuilt app/build/outputs/apk/selfBuilt/app-selfBuilt.apk
```

The result installs as Throwing Wood Test. Keep it off GitHub Releases.
A different developer machine or CI runner generally has a different
debug certificate. A tester moving to Preview can keep Test installed.

## Prepare a GitHub prerelease

1. Bump `versionCode` in the app for every update. Keep the engine version
   and the APK build number distinct. Use a tag such as
   `v3.2.0-preview.1` for the first preview.
2. Build from a clean, reviewed commit with passing CI. Keep the Preview
   keystore and its backup outside the repository. Keep the original
   certificate fingerprint for future comparisons. The certificate
   identifies the signer. The file checksum changes for every new APK.
3. Sign locally with the dedicated key. Set `PREVIEW_KEYSTORE` to its path,
   `PREVIEW_ALIAS` to the signing alias and `PREVIEW_CERT_SHA256` to the
   trusted certificate fingerprint. Let the signing tool prompt privately.
   Adjust the output name when the version or build changes.

```sh
./gradlew :app:assemblePreview
out=Throwing-Wood-3.2.0-preview.1.apk
"$ANDROID_HOME/build-tools/36.0.0/apksigner" sign \
  --ks "$PREVIEW_KEYSTORE" --ks-key-alias "$PREVIEW_ALIAS" \
  --out "$out" app/build/outputs/apk/preview/app-preview-unsigned.apk
scripts/check-apk preview "$out" "$PREVIEW_CERT_SHA256"
shasum -a 256 "$out" > "$out.sha256"
```

4. Install that exact APK from Downloads on an emulator. Open Practice,
   throw a baton and play Backyard. For an update, install over the
   previous preview and check that a saved game survives. Check the links:
   `adb shell pm get-app-links com.throwingwood.app.preview` shows both hosts
   `verified`, and a pitch link tapped in Messages opens the app.
5. Prepare a [GitHub prerelease](https://docs.github.com/en/repositories/releasing-projects-on-github/managing-releases-in-a-repository)
   targeting the tested commit. Attach only the signed Preview APK and
   checksum. Include changes, minimum Android version, install steps,
   known limitations and the signing certificate SHA-256. Keep it a draft
   until publication is authorized. A published prerelease is public.
6. Download the published file, compare the checksum and rerun
   `scripts/check-apk preview` on it. Share the versioned release link.

[Android signing](https://developer.android.com/studio/publish/app-signing)
and [installing outside a store](https://developer.android.com/distribute/marketing-tools/alternative-distribution)
cover the platform requirements.

## Candidate records and Google Play

Run the complete Android and Steam workflow manually on the reviewed main commit
when preparing a release. It builds and checks the self-built APK, an unsigned
Preview APK and a release AAB. The last two artifacts each include a JSON
receipt with the commit, game version, Android version code, engine and SHA-256.
CI artifacts are build inputs. Never distribute the unsigned files.

For Preview, after signing and running `scripts/check-apk preview`, run
`python3 scripts/artifact.py preview "$out"` again for the actual signed file.
For Play use `./gradlew :app:bundleRelease` on the same clean commit with
the approved Play configuration. Use the Play upload key, verify the signed
bundle with jarsigner, and write its receipt with
`python3 scripts/artifact.py play path/to/signed.aab`. Keep the Play application ID,
upload key, store signing certificate, version codes and rollout independent
from Preview. Verify an update through the approved test track, including
saved games and app links, before promotion. Play uploads and tracks require
the owner's direction. A Preview tag does not indicate a Play release.

Only literal true enables a social switch. A missing switch leaves it off.
Wait for the settings request or its cached fallback before opening an incoming
link. Only the Play package uses the Android online minimum, and only when
the advertised store build can satisfy it.
