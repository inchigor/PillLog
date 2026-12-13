# Security policy

## Supported versions

Security fixes are prepared for the latest public release.

## Reporting a vulnerability

Please report security issues privately, not in public issues.

- Preferred: GitHub private advisory ("Report a vulnerability" in the Security tab)
- Alternative: Telegram https://t.me/inchigor

You can expect an initial reply within a few days. Please include the app version, Android version, the affected feature and steps to reproduce using fictional data.

Keep exploitable details, real medication records, backup files, credentials, and identifiers out of public issues. If the private form is unavailable, ask the maintainer for a private channel in a public issue without including vulnerability details. The maintainer should acknowledge reports, coordinate fixes, and agree on disclosure timing with reporters.

## Scope

PillLog is an offline medication diary for Android. Relevant areas include local storage of medication records, password-protected and scheduled encrypted backups, PDF/CSV exports, reminder notifications and exact-alarm handling. The app has no INTERNET permission and no server.

## Release verification

Obtain APKs from the project's GitHub Releases. Check the SHA-256 of the file and compare the signing certificate with the fingerprint published by the maintainer. A matching file hash is only as trustworthy as the source of that hash. See [build and installation](docs/build.md).
