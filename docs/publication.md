# Development and releases

PillLog ships one universal signed APK per stable release. ObtainX can follow the public GitHub repository URL.

1. Start each change on a short-lived branch from `main`. Review the diff before merging. Keep local SDK settings, keystores, credentials, backups and emulator captures outside Git. Use fictional records in checks and screenshots.
2. For a release, set `versionName` and increase `versionCode` above both `lastPublishedCode` and the code in the latest published APK. Keep `com.pilllog.app` and the permanent signing key. Update the changelog.
3. Run lint and focused emulator checks. Test a fresh install and a same-signer upgrade using fictional data. Use the [local release script](build.md#build-a-release-apk) to build the APK, verify the pinned signer and generate SHA-256.
4. Tag the exact build commit, for example `v1.0.1`. Create a stable GitHub Release for that tag with release notes, the universal APK and its matching `.apk.sha256`. Verify anonymous downloads and compare the downloaded checksum. Check that ObtainX finds the release.
5. Record the published code in `lastPublishedCode` on `main`. Keep previous tags and assets available so users can verify which source and certificate produced an APK.

The [build guide](build.md) covers local builds and signature verification. The [release transition guide](release-transition.md) covers the signing key, its encrypted backup and the migration from debug builds.
