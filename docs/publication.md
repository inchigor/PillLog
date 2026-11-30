# Publication checklist

The first public release uses GitHub Releases and a single universal signed APK. ObtainX tracks the GitHub repository URL. All app features remain free. Optional support uses GitHub Sponsors after the maintainer has an active profile. The example funding file has no live account configured.

1. Review the intended public tree and commit identity. Confirm rights to publish the source, artwork, and screenshots under the supplied license terms. Use a deliberately reviewed public branch or a clean public import if the local author email should remain private. Push only the selected branch and release tag. Local capture directories, debug keystores, SDK configuration and IDE files remain local.
2. Choose the repository owner and enable private vulnerability reporting before sharing the URL. Configure the optional GitHub Sponsors profile and activate the example funding file only after confirming its destination.
3. Approve and create the permanent release key, keep the key and passwords outside Git, test the key backup, and record the public certificate fingerprint. See [release transition](release-transition.md) for the debug-to-release migration and rollback.
4. Run lint and emulator tests, build and sign using [the release script](build.md#build-a-release-apk), and verify the APK signature and checksum. Test a fresh install and a same-signer upgrade with fictional data. Confirm the installed APK has no INTERNET permission.
5. Publish the exact matching source tag, for example `v1.0.0`. Publish one universal `PillLog-v1.0.0.apk`, its `.apk.sha256`, the signing certificate fingerprint, and release notes. Keep test and unsigned APKs out of the release. Make the corresponding source and licensing information accessible from the same release.
6. Test the public repository URL in ObtainX. Validate detection, install, and then upgrade to a higher-versionCode signed build. Record the published versionCode for the next release.

[GitHub private vulnerability reporting](https://docs.github.com/en/code-security/how-tos/report-and-fix-vulnerabilities/configure-vulnerability-reporting/configure-for-a-repository) · [ObtainX](https://github.com/bikram-agarwal/ObtainX)
