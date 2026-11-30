# Build and install PillLog

## Requirements

- JDK 25 for the Gradle daemon. The application compiles to JVM 17 bytecode.
- Android SDK platform 37 and Android Build Tools 36.0.0. Set `ANDROID_HOME` to the SDK directory. Android Studio can provide the JDK and SDK.
- Gradle Wrapper from this repository. The first build needs access to the configured dependency repositories. The installed app works offline.

The package stays `com.pilllog.app`. The minimum Android version is API 26. Gradle, AGP, Kotlin, KSP, and dependency versions are pinned in the build files. `release/version.properties` is the version source for APKs.

## Debug build and tests

```sh
./gradlew :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
adb devices -l
adb -s YOUR_EMULATOR_SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
adb -s YOUR_EMULATOR_SERIAL install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s YOUR_EMULATOR_SERIAL shell am instrument -w com.pilllog.app.test/androidx.test.runner.AndroidJUnitRunner
```

Grant notification permission on the test emulator before running notification tests. Use fictional data. A locally generated debug certificate is specific to that signing key. A differently signed installation with the same package cannot be updated in place.

## Build a release APK

To compile an unsigned candidate without supplying a key:

```sh
scripts/release-apk.sh --unsigned
```

For a distributable build, set these environment variables in a private shell or password-manager runner. Keep the keystore outside the repository. The password variables must be exported for Android's signing tool.

| Variable | Value |
| --- | --- |
| `PILLLOG_RELEASE_KEYSTORE` | Path to the permanent release keystore |
| `PILLLOG_RELEASE_KEY_ALIAS` | Release key alias |
| `PILLLOG_RELEASE_STORE_PASSWORD` | Keystore password |
| `PILLLOG_RELEASE_KEY_PASSWORD` | Key password |
| `PILLLOG_RELEASE_CERT_SHA256` | Optional override that must match the pinned public fingerprint |

The official signing fingerprint is recorded in [release/signer.sha256](../release/signer.sha256). Run `scripts/release-apk.sh`. It builds and verifies the package, version and zip alignment, checks for INTERNET permission, signs, checks the expected certificate, and writes a universal `dist/PillLog-vX.Y.Z.apk` and `.apk.sha256` file. Signing passwords are passed by environment-variable name to `apksigner`. The script rejects a debug signer and a version code that is no higher than the checked-in publication baseline.

Before a release, compare `lastPublishedCode` with the latest published APK, increase `versionCode`, and make sure the tag and `versionName` match. After publication record the published code in `lastPublishedCode` before preparing the next candidate. Build the unsigned artifact twice from the same source and pinned tools, compare hashes, and retain the exact commit and build inputs. Record the signed APK checksum and public certificate fingerprint with the release. See [release checklist](publication.md).

## Installing and updating

After publication, download the universal APK and its checksum from GitHub Releases. Compare the certificate fingerprint with the maintainer's published fingerprint. Android may ask whether your browser or file manager is allowed to install apps.

```sh
shasum -a 256 -c PillLog-v1.0.0.apk.sha256
apksigner verify --print-certs PillLog-v1.0.0.apk
adb -s YOUR_DEVICE_SERIAL install -r PillLog-v1.0.0.apk
```

To use ObtainX, add the public **repository URL** as a GitHub source. Select only the universal `PillLog-v…apk` asset if a filter is needed. Regular updates retain the same package and signer and increase `versionCode`. Check detection and a signed upgrade with ObtainX after the public URL and release exist. [ObtainX source and documentation](https://github.com/bikram-agarwal/ObtainX)

Moving from an installed debug copy to the public signer requires a verified backup and a separate migration. Read [the transition plan](release-transition.md) before uninstalling or replacing a copy with data. [Android signing rules](https://developer.android.com/studio/publish/app-signing)
