![PillLog — Your medication. Your data.](docs/screenshots/social-preview.png)

**A private, offline medication diary for Android.** Plan reminders, log what you actually took, and keep track of what is left.

[Русский](README.ru.md) · [Build and install](docs/build.md) · [Privacy](PRIVACY.md) · [Changelog](CHANGELOG.md)

**[Download the latest release](https://github.com/inchigor/PillLog/releases/latest)**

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

All names, schedules, and intake records shown here are fictional emulator fixtures.

| Today | History | Medications | Settings |
| --- | --- | --- | --- |
| <img src="docs/screenshots/today-light.png" alt="Today, light theme" width="180"> | <img src="docs/screenshots/history-light.png" alt="History, light theme" width="180"> | <img src="docs/screenshots/medications-light.png" alt="Medications, light theme" width="180"> | <img src="docs/screenshots/settings-light.png" alt="Settings, light theme" width="180"> |
| <img src="docs/screenshots/today-dark.png" alt="Today, dark theme" width="180"> | <img src="docs/screenshots/history-dark.png" alt="History, dark theme" width="180"> | <img src="docs/screenshots/medications-dark.png" alt="Medications, dark theme" width="180"> | <img src="docs/screenshots/settings-dark.png" alt="Settings, dark theme" width="180"> |

| Expanded calendar | About PillLog |
| --- | --- |
| <img src="docs/screenshots/today-month-light.png" alt="Expanded calendar" width="180"> | <img src="docs/screenshots/about-light.png" alt="About PillLog" width="180"> |
| <img src="docs/screenshots/today-month-dark.png" alt="Expanded calendar" width="180"> | <img src="docs/screenshots/about-dark.png" alt="About PillLog" width="180"> |

| Medication appearance | |
| --- | --- |
| <img src="docs/screenshots/editor-light.png" alt="Medication appearance, light" width="180"> | <img src="docs/screenshots/editor-dark.png" alt="Medication appearance, dark" width="180"> |

## Installation and updates

Download the signed APK from [GitHub Releases](https://github.com/inchigor/PillLog/releases/latest) and verify it with the matching SHA-256 file. For updates, add `https://github.com/inchigor/PillLog` to [ObtainX](https://github.com/bikram-agarwal/ObtainX). See [installation and signature verification](docs/build.md#installing-and-updating).

## Source and license

Build from source with the [Gradle instructions](docs/build.md). PillLog is licensed under [GPL-3.0-only](LICENSE). Bundled libraries retain their own [licenses and notices](licenses/NOTICE.md). Report security issues through the private channel described in [SECURITY.md](SECURITY.md).
