# Changelog

## 1.6.0 · 2027-01-01

- Fix editing medications that have no schedule: the General tab now opens and saves correctly.
- Add medication-level dosage and expiry date fields to the editor and medication details for both scheduled and unscheduled medications.
- Preserve dosage, expiry date and notes when moving a cabinet item into medications; the move is atomic and does not overwrite existing medications.
- Keep disabled schedules off across archiving and restoring, and correctly re-enable a schedule with the same settings.
- Migrate the database to schema 15 and use backup format version 4 while continuing to read older backups.
- Medication expiry dates are displayed in medication details; quiet expiry notices remain tied to cabinet items.
- Update privacy and backup documentation.

## 1.5.1 · 2026-12-21

- Keep backups restorable: the cabinet editor, repository and backup validator share the same field limits; manual and scheduled exports validate the snapshot before writing; existing oversized cabinet items are flagged for editing instead of being truncated silently.
- Keep fractional cabinet quantities exact while typing, including intermediate separators such as `1.` and `1,`.
- Make visit reminders reliable: keep the three delivery timestamps independent when one notice changes or the visit moves, cancel stale cards, re-arm a future card after a backward clock change, and request notification access when saving a visit with reminders enabled or show a warning with a settings shortcut.
- Persist Silent and Default appointment sounds separately.
- Preserve the visit draft after adding the first doctor and require an explicit doctor or No doctor choice once doctors exist.
- Normalize legacy temporary pauses atomically during restore, update active course-end cards when lock-screen privacy changes, show doctors and visits in restore summaries and documentation, and fix the Leaf Add appointment label and daylight-saving visit status.
- Refresh the duplicated doctor-directory screenshots and document 12 shapes.

## 1.5.0 · 2026-12-19

- Add a Doctors section: a directory of doctors with specialty, clinic, phone, address and note, and visits planned with a doctor, date, time and note. Upcoming and past visits are listed separately.
- Plan a visit without saving a doctor: choose "No doctor" and give the visit a title, for lab tests, vaccinations or one-off visits.
- Get visit reminders the day before at the time you choose, a chosen time before the visit and at the visit itself; each of the three can be turned off for a visit.
- Mark a visit as attended or missed after its time, and keep past visits in history.
- Choose a separate notification sound for visit reminders; they follow the app's sound, vibration and privacy settings.
- Add a scoop form for protein and creatine, with a measuring-scoop icon and plural units.
- New launcher icon: a pine in a pill.
- No internet access, as usual: everything stays on the device.

## 1.4.0 · 2026-12-15

- Add the Leaf visual style next to Quiet Forest: warm paper tones, serif headings, thin rules and small radii, switchable in settings.
- Leaf keeps large labels and touch targets and follows the system font size up to 200%, so it stays comfortable with weaker eyesight. Both styles keep the high-contrast and soft readability modes.
- Status marks differ by shape as well as colour, so they stay clear with colour vision deficiency, and the Leaf palette now has its own contrast test.
- Merge the archive into the cabinet: finished medicines keep their history, show the last intake and return to intake in one tap.
- Simplify Today: a card shows only the medicine, time, amount and action; taken intakes sink to the bottom, smaller, under a "Taken today" heading.
- Group intakes that share a time, with a mark-all action for that group.
- Show the whole calendar week and let the week start on Monday or Sunday.
- Pick a colour for a cabinet item, say "about" for the coverage of drops and sprays, and use short unit labels so stock lines do not wrap.
- Bring the home widget to the Leaf style.

## 1.3.1 · 2026-12-14

- Compact the intake cards and align the calendar and navigation type with the design.
- Soften the shading of the medicine icons.
- Choose a colour for a cabinet item in its editor; the colour is kept when the item becomes a medication.

## 1.3.0 · 2026-12-14

- Redesign every screen around the Quiet Forest design: full-bleed forest headers, segmented day progress, compact navigation, and consistent cards and typography.
- Add a home widget in compact and list sizes: today's progress, the next intake, and confirm or undo from the home screen, with its own appearance settings.
- Keep the medicine icon and a labelled action on intake cards with the largest system font, and fix wrapping on the main screens.
- Add full-screen snowfall with a snow-globe swirl on shake, snow piling against the edges, a slow settle and haptic feedback. Seasonal snow also switches the landscape to its winter palette.
- Add readability modes, bold text, clear borders and a motion switch in settings.
- Show the remaining stock with an explicit "Stock" label, keep calendar statuses distinguishable on the selected day, and fix the default quantity of an unplanned intake.
- Differentiate status marks by shape as well as colour, including on the selected calendar day, and check the palette against a deuteranopia simulation.
- Bring the widget to the same palette, including the high-contrast and soft modes, and match its progress segments to the number of intakes.

## 1.2.0 · 2026-12-09

- Add a home cabinet for medicines you keep at home but are not taking right now, with name, form, quantity, an optional expiry date, and a note. Cabinet items do not create schedules and do not appear on Today.
- Show expiry status for cabinet items and send a quiet expiry notice when an item expires within 30 days, repeated at most once a week. The notice can be turned off in reminder settings.
- Add an "Add to medications" action that creates an active medication from a cabinet item and moves its quantity into stock.
- Add "Star on GitHub" and "Support development" links to the About screen.
- Update the Room schema to version 10 and include the home cabinet in backups. Backups created by 1.2.0 are not backwards compatible with 1.1.0; 1.2.0 restores backups made by 1.1.0 and earlier.

## 1.1.0 · 2026-12-05

- Add unplanned intake records that are independent of a schedule and do not create reminders.
- Add flexible schedules: weekdays or every N days, an individual quantity for each time, and a no-schedule manual mode.
- Add temporary reminder pauses through a chosen date. Planned entries, history, and stock stay available, and intakes can still be confirmed manually.
- Add an optional app lock with Android biometrics or device credential. PillLog locks again after 30 seconds in the background; the database itself is not encrypted.
- Add an optional course-end notice on the last scheduled day.
- Improve stock coverage estimates for interval schedules and per-time quantities.
- Update the Room schema to version 9 and extend the backup model. Backups created by 1.1.0 are not backwards compatible with 1.0.x; 1.1.0 can restore backups made by 1.0.x.

## 1.0.5 · 2026-12-01

- Fix sequential reminder sound playback, including background playback on Android 17.
- Clear outstanding reminders when archiving a medication.
- Allow permanent deletion of a medication and its related records after confirmation.

## 1.0.4 · 2026-11-30

- Group reminders by scheduled date and time. Mark selected intakes in a dedicated confirmation panel or snooze the group.
- Tap a reminder to open and highlight its time on Today.

## 1.0.3 · 2026-11-30

- Refine the medication appearance editor with a compact preview, 11 selectable shapes and 24 colors. Existing medication appearances are preserved.
- Use the chosen color on the medication shape with a soft tinted background and a contrasting outline for light shapes.

## 1.0.2 · 2026-11-30

- Let users record an intake already taken before its scheduled time on Today, after an explicit confirmation. Undo restores the upcoming reminder.

## 1.0.1 · 2026-11-30

- Expand the Today calendar from a week to a month and swipe between periods.
- Compact history cards and clarify empty journal periods.
- Separate schedule and stock details and show complete-day coverage for active schedules.
- Show the current app language in Settings and add an About screen with the installed version and project links.

## 1.0.0 · 2026-11-30

- Offline Android medication journal with light and dark themes and English and Russian interfaces.
- Scheduled intakes, confirmation and undo, seven-day history cards, and a detailed journal.
- Recurring schedules, course dates, schedule pauses, archives, fractional stock, and optional low-stock notifications.
- Reminder repeats, snoozing, sound and privacy controls, and notification diagnostics.
- Local backup and restore, optional encrypted scheduled backups, and PDF/CSV history export.
- Initial public documentation, GPL-3.0-only license, and local signed-APK build workflow.
- App language shortcut on Android 13+, localized notification channel names and PDF timestamps, and corrected stock-unit inflections.
