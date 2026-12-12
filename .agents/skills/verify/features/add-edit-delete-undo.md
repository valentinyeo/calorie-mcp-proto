# Add, edit, delete and undo a food

A user adds a food from the round add button, edits an entry's calories and portion by tapping its
row, deletes an entry, and takes the delete back within 30 seconds with the Undo bar. The same
add, edit, delete and restore are also the four app routes the Android app calls, so a break here
breaks the APK too.

## Sub-features

- `add-entry` saves a food with a name, kcal and optional portion, and the day total rises.
- `edit-entry` changes kcal or portion on an existing entry, and the total moves with it.
- `delete-entry` soft deletes the row, removes it from the list and drops the total.
- `undo-delete` restores the same row, once, with its original time and source.
- `source-label` shows `Added in the app` for app entries and `Added from Claude` for MCP entries.
- `sheet-dismiss` closes the add or edit sheet without writing anything.

## How to get to it (user POV)

- Home screen, the round `+` button in the bottom right opens the add sheet.
- Home screen, tap any entry row to open the edit sheet for that entry.
- Edit sheet, `Delete entry` deletes it and the Undo bar appears at the bottom.
- Undo bar, `Undo` puts the entry back.
- Add or edit sheet, `Close` dismisses it with no change.

## Driving it with verifier/drive.mjs

Preconditions: signed in on today's home with the seed data, and `node verifier/drive.mjs text '.total-number'` reads `835`.

- **Open the add sheet.** Run `node verifier/drive.mjs click '[aria-label="Add food"]'` then `node verifier/drive.mjs text '[aria-label="Add food form"]'`. The sheet shows Food, Calories, Portion (optional) and `Add to log`.
- **Add a food.** Run `node verifier/drive.mjs fill 'label=Food' 'Toast, wholemeal'`, `node verifier/drive.mjs fill 'label=Calories' '90'`, `node verifier/drive.mjs fill 'label=Portion (optional)' '1 slice'`, `node verifier/drive.mjs click 'role=button[name="Add to log"]'`. The sheet closes, the row `Toast, wholemeal` appears at the top of today's entries and `.total-number` reads `925`.
- **Edit it.** Run `node verifier/drive.mjs click '.row'` then `node verifier/drive.mjs text '[aria-label="Edit entry form"]'`, `node verifier/drive.mjs fill 'label=Calories' '120'`, `node verifier/drive.mjs click 'role=button[name="Save entry"]'`. The row shows `120 kcal` and the total reads `955`.
- **Delete it.** Run `node verifier/drive.mjs click '.row'`, `node verifier/drive.mjs click 'role=button[name="Delete entry"]'`, `node verifier/drive.mjs text '.undo'`. The row is gone, the total is back to `835`, and the bar reads `Deleted Toast, wholemeal`.
- **Undo it.** Run `node verifier/drive.mjs click 'role=button[name="Undo"]'` then `node verifier/drive.mjs text '.row-kcal' --nth 0`. The entry is back exactly once with `120 kcal`, and the total reads `955`.
- **API view of the same path.** Run `node verifier/drive.mjs http POST "$API_URL/api/app/entries" '{"name":"Banana","kcal":105}' --token`, then `node verifier/drive.mjs http DELETE "$API_URL/api/app/entries/5" --token`, then `node verifier/drive.mjs http POST "$API_URL/api/app/entries/5/restore" --token`. Each response carries the whole `day`, and the restore returns the entry with its original `eaten_at` and `source`.

## Gotchas

- The Undo bar is per session and disappears after 30 seconds. Restoring later than that returns
  `404` from `POST /api/app/entries/<id>/restore`; that is the intended behaviour in `src/db.ts`,
  not a bug to report.
- Entry ids are per database, not per account, so a hardcoded `/api/app/entries/5` only works on a
  freshly seeded instance. Read the id from the `day` response first.
- `.row` matches every entry row. Add `--nth 0` to pick the newest one, and remember that rows are
  newest first.
- The sheet is a form: filling Calories without a Food name leaves `Add to log` disabled, and the
  email-only sign-in flow means a rejected write shows a message instead of throwing.
- The API rejects unknown fields (`src/app-api.ts` uses a strict schema) and a `kcal` above 20000
  with `400`. A test that hand-builds a body with an extra field will fail for that reason alone.
- Deleting does not free the row. Undo restores it, so do not assert that the count of rows in the
  database dropped.
