![PillLog — Your medication. Your data.](docs/screenshots/social-preview.png)

[![Latest release](https://img.shields.io/github/v/release/inchigor/PillLog?label=Latest%20release&color=40654e)](https://github.com/inchigor/PillLog/releases/latest)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-40654e)
[![GPL-3.0-only](https://img.shields.io/badge/license-GPL--3.0--only-40654e)](LICENSE)
![Offline](https://img.shields.io/badge/privacy-offline-40654e)

**A private, offline medication diary for Android.** Plan reminders, log what you actually took, and keep track of what is left.

[Русский](README.ru.md) · [Build and install](docs/build.md) · [Privacy](PRIVACY.md) · [Changelog](CHANGELOG.md)

**[Download APK — latest release](https://github.com/inchigor/PillLog/releases/latest)**

PillLog is free and open source. Every feature is available without ads, accounts, subscriptions, or paid limits.

## What you can do

- **Today** shows scheduled intakes and stock. Confirm an individual intake or a group, undo a mistake, and explicitly record a missed intake. An unconfirmed intake stays unconfirmed.
- **History** gives each medication a seven-day card and a detailed journal. Export a chosen period and selected medications to PDF or CSV.
- **Medications** supports recurring schedules, finite courses, pauses, archive, fractional stock, and optional low-stock alerts.
- **Reminders** group intakes scheduled for the same time, offer selective confirmation and snooze, and support repeat notifications, sound settings, and diagnostics. Android controls actual delivery, sound, and lock-screen presentation.
- **Backups** can be exported and restored locally. Optional encrypted automatic backups run daily or weekly to a local folder you choose.

PillLog records the information you enter. It provides no medication catalog, prescribing advice, or dose recommendations. Android 8.0 or newer is required. English and Russian, light and dark themes are supported.

On Android 13 and newer, use **Settings → App language** in PillLog to select a language independently of Android; earlier versions follow the system language.

## Screenshots

All screenshots use fictional data.

| Today | History | Medications | Appearance |
| --- | --- | --- | --- |
| <img src="docs/screenshots/showcase-today-light.png" alt="Today" width="180"> | <img src="docs/screenshots/showcase-history-dark.png" alt="History" width="180"> | <img src="docs/screenshots/showcase-medications-light.png" alt="Medications" width="180"> | <img src="docs/screenshots/showcase-appearance-light.png" alt="Appearance" width="180"> |

[View full screenshot gallery](docs/screenshots/README.md)

## Installation and updates

Download the signed APK from [GitHub Releases](https://github.com/inchigor/PillLog/releases/latest) and verify it with the matching SHA-256 file. For updates, add `https://github.com/inchigor/PillLog` to [ObtainX](https://github.com/bikram-agarwal/ObtainX). See [installation and signature verification](docs/build.md#installing-and-updating).

## Source and license

Build from source with the [Gradle instructions](docs/build.md). PillLog is licensed under [GPL-3.0-only](LICENSE). Bundled libraries retain their own [licenses and notices](licenses/NOTICE.md). Report security issues through the private channel described in [SECURITY.md](SECURITY.md).
