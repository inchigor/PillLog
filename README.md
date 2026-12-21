# PillLog — offline pill reminder and medication tracker

![PillLog — Your medication. Your data.](docs/screenshots/social-preview.png)

<p align="center">
  <a href="https://github.com/inchigor/PillLog/releases/latest"><img src="https://img.shields.io/github/v/release/inchigor/PillLog?label=release&amp;color=40654e" alt="Latest release"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-40654e" alt="Android 8.0 and newer">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0--only-40654e" alt="GPL-3.0-only license"></a>
  <img src="https://img.shields.io/badge/privacy-offline-40654e" alt="Offline">
  <br>
  <a href="https://alternativeto.net/software/pilllog/about/" target="_blank"><img src="https://alternativeto.net/static/badges/badge-compact-light.svg" alt="PillLog — listed on AlternativeTo" width="171" height="58"></a>
</p>

**Your medication. Your data.** PillLog helps you plan reminders, record what you actually took, and track your stock privately on Android.

[Website](https://inchigor.com/pilllog/) · [Build and install](docs/build.md) · [Backups](docs/backups.md) · [Privacy](PRIVACY.md) · [Changelog](CHANGELOG.md)

<p align="center">
  <a href="https://github.com/inchigor/PillLog/releases/latest"><img src="https://img.shields.io/badge/Download_APK-latest_release-40654e?style=for-the-badge" alt="Download APK — latest release"></a>
</p>

Free and open source, with no ads, accounts, subscriptions, or paid features.

## Features

- **Stay on schedule:** set reminders by weekdays or every N days, use different quantities for each time, or switch to a no-schedule manual mode. Snooze grouped notifications, adjust repeat and sound settings, and pause reminders temporarily or indefinitely.
- **Keep an accurate diary:** confirm individual or grouped intakes, undo a mistake, explicitly record a missed intake, or add an unplanned intake outside the schedule. An unconfirmed intake is never automatically marked as missed.
- **Know what is left:** use fractional stock tracking, optional low-stock alerts, and stock coverage estimates; archive medications you no longer need to see.
- **Keep a home cabinet:** track medicines you keep at home but are not taking right now, with quantity, expiry dates, and a quiet expiry notice; move an item into active medications in one tap.
- **Review and share your history:** browse seven-day cards and a detailed journal, or export selected medications and dates to PDF or CSV.
- **Keep control of your data:** No internet permission, no trackers, no analytics. Your data stays on your device. Work offline, export and restore local backups, opt in to encrypted daily or weekly backups in a chosen folder, and optionally lock the app with Android biometrics or device credentials.
- **Make it yours:** Customize your medications with 12 icon shapes and 24 colors. Choose between light and dark themes. Use the app in English or Russian.

## Screenshots

All screenshots use fictional data.

| Today · Quiet Forest | Today · Leaf | History | Medications |
| --- | --- | --- | --- |
| <img src="docs/screenshots/forest-today-light.png" alt="Today in the Quiet Forest style" width="180"> | <img src="docs/screenshots/leaf-today-light.png" alt="Today in the Leaf style" width="180"> | <img src="docs/screenshots/forest-history-dark.png" alt="History" width="180"> | <img src="docs/screenshots/leaf-medications-light.png" alt="Medications" width="180"> |

[View full screenshot gallery](docs/screenshots/README.md)

## Installation and updates

Download the signed APK from [GitHub Releases](https://github.com/inchigor/PillLog/releases/latest) and verify it using the matching SHA-256 file. For updates, add `https://github.com/inchigor/PillLog` to [ObtainX](https://github.com/bikram-agarwal/ObtainX). See [installation and signature verification](docs/build.md#installing-and-updating).

## FAQ

**Does PillLog work offline?**

Yes. No internet permission, no trackers, no analytics. Your data stays on your device unless you choose to export it; no account is needed.

**Is PillLog free and open source?**

Yes. All features are free, without ads or subscriptions. The source is available under GPL-3.0-only with [attribution terms](ATTRIBUTION.md).

**Which Android versions are supported?**

Android 8.0 and newer.

**Why might a reminder not appear or sound as expected?**

Android settings control notification delivery, sound, and lock-screen presentation. Check the app’s reminder diagnostics and your device settings.

**Can I move my data to another device?**

Yes. Export a local backup and restore it on the other device. You can also enable encrypted scheduled backups to a local folder you choose. See [backups and compatibility](docs/backups.md) for details.

**Can I open a 1.2.0 backup in PillLog 1.1.0?**

No. Backups created by 1.2.0 include the home cabinet, which 1.1.0 cannot read. Restore them only in 1.2.0 or newer. PillLog 1.2.0 can restore backups created by 1.1.0 and older.

**Does PillLog recommend medicines or doses?**

No. It records the information you enter; it has no medication catalog or treatment and dosage recommendations.

On Android 13 and newer, choose the app language in **Settings → App language**; Android 8–12 follows the system language.

## Source and license

Build from source with the [Gradle instructions](docs/build.md). PillLog is licensed under [GPL-3.0-only](LICENSE) with [attribution terms](ATTRIBUTION.md). Bundled libraries retain their own [licenses and notices](licenses/NOTICE.md). Report security issues through the private channel described in [SECURITY.md](SECURITY.md).
