# Backups and restore

PillLog keeps its working database on the device. Backups are optional local files that you create and store yourself. The app has no network permission and does not upload backups.

[Main README](../README.md)

## What a backup contains

A backup contains medications with their dosages and expiry dates, schedule revisions, intake history, stock records, home cabinet items, doctors and their contact details and notes, visits and their attendance status, and the preferences stored in the app database. It does not contain Android permissions, notification-channel settings, the selected backup folder permission, the app-lock setting, or the password used for scheduled backups. Configure those again after moving to a new installation.

## Manual backup

1. Open **Settings → Backup**.
2. Choose **Export backup**.
3. Pick a folder and file name.
4. Turn on **Protect with password** and enter the same password twice. Use at least 8 characters and store the password separately.
5. Save the file and keep a second copy somewhere safe.

An encrypted backup is protected with AES-GCM. The password is not stored in the file and cannot be recovered by PillLog. Without the password, the backup cannot be restored.

## Scheduled backups

In **Settings → Backup** you can choose a folder and enable encrypted daily or weekly backups. Android grants access to that folder through the system file picker. The backup password is wrapped with a key in Android Keystore on this installation; after reinstalling or moving to another device, select the folder and enter the password again.

PillLog keeps a limited rotation of scheduled backups in the selected folder. A backup should be checked before relying on it: open **Restore backup**, select the file, enter its password, and stop at the confirmation screen if you only want to verify it. The confirmation screen shows how many medications, history records, doctors and visits were read.

## Restore

1. Open **Settings → Backup → Restore backup**.
2. Select the backup file.
3. Enter its password if requested.
4. PillLog validates the envelope, checksum, encrypted payload, and data before showing the confirmation summary.
5. Confirm only if you intend to replace the current data. Cancel otherwise.

Restoring a backup replaces the current medication, doctor and visit data and database preferences. Export a fresh backup first if the current data may still be needed.

## Compatibility

- PillLog 1.5.0 uses backup format version 3 and includes doctors and visits. Restore these backups in 1.5.0 or newer.
- PillLog 1.6.0 uses backup format version 4 and adds medication dosage and expiry dates. Restore these backups in 1.6.0 or newer.
- PillLog 1.2.0 can restore backups created by 1.1.0 and 1.0.x; missing fields receive their defaults.
- Backups created by PillLog 1.2.0 are **not backwards compatible with 1.1.0**. They include home cabinet items that 1.1.0 does not read. Restore them only in PillLog 1.2.0 or newer.
- Backups created by PillLog 1.1.0 are not backwards compatible with 1.0.x. They include schedule and history fields that 1.0.x does not read.
- Keep the app updated before restoring a backup made by a newer version.
- A backup made by a newer version may also be unreadable by an older release even when the file envelope opens. Do not rely on forward compatibility.

## Privacy

Backup files contain personal medical data even when encrypted metadata is minimal. Do not attach them to public bug reports, issues, or chats. The app requests no INTERNET permission and has no analytics or cloud backup.

See also [Privacy policy](../PRIVACY.md) and [Build and install](build.md).
