# Privacy

PillLog operates offline. The app has no Internet permission, accounts, analytics, ads, telemetry, or crash-reporting service. It does not send medication records to a PillLog server.

## What stays on your device

PillLog stores the medication names, dosages, expiry dates and notes you enter, schedules, intake timestamps and statuses, stock records, home cabinet items, doctors and their contact details and notes, visit titles, dates, times, notes and attendance status, and preferences in its Android app storage. The app relies on Android storage protections for its working database. Password encryption is available for backup files. The optional app lock requires Android biometric or device authentication before showing the interface and relocks after 30 seconds in the background; it does not encrypt the database. When lock-screen privacy is on, PillLog uses generic notification text. Android also applies its own notification and lock-screen settings.

## Files you choose to create

- Backups contain medication records including dosages and expiry dates, history, stock, home cabinet items, doctor and visit records, and database preferences. A manual backup can be password-protected. Scheduled backups use password encryption and a local Android storage folder you select. Android Keystore protects the password stored on this device for scheduled copies.
- PDF and CSV exports are readable files containing your chosen history. Android's file picker controls the destination. Any sharing or syncing by that destination is outside PillLog.
- Copies and exports saved outside the app can remain after uninstalling it. Delete them separately if you no longer need them. Clearing app data removes its local records and preferences.

See [Backups and restore](docs/backups.md) for encryption, rotation, restore, and version compatibility.

Android notification permission controls posting. Exact-alarm access is used for time-sensitive reminders, vibration follows the channel setting, and boot handling restores scheduled work. Android's system backup for the app is disabled.

Public screenshots use fictional data. Keep real medication lists, exports, and backup files out of GitHub issues and discussions.
