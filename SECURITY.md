# Security policy

## Supported versions

Security fixes are prepared for the latest public release. While the first release is in preparation, use the current default branch to reproduce problems with fictional records.

## Reporting a vulnerability

Once private reporting is enabled on the public GitHub repository, open **Security → Advisories → Report a vulnerability**. Include the app version, Android version, affected feature, steps using fictional data, and the expected impact.

Keep exploitable details, real medication records, backup files, credentials, and identifiers out of public issues. If the private form is unavailable, ask the maintainer for a private channel in a public issue without including vulnerability details. The maintainer should acknowledge reports, coordinate fixes, and agree on disclosure timing with reporters.

## Release verification

Obtain APKs from the project's GitHub Releases. Check the SHA-256 of the file and compare the signing certificate with the fingerprint published by the maintainer. A matching file hash is only as trustworthy as the source of that hash. See [build and installation](docs/build.md).
