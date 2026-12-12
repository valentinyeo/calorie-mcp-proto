# Sign in and open today's home

A user opens the app, signs in with email and password, and lands on today's home: calories eaten
today against the daily goal, the progress bar, Protein, Carbs and Fat, and the day's entries.
This is the smoke feature and it runs on every pull request. The session survives a reload, and
signing out returns the sign-in form.

## Sub-features

- `signin-form` shows the `Sign in to Calorie Tracker` form with Email and Password.
- `home-hero` shows `Calories eaten today`, the total, `of 2000 kcal goal` and calories left.
- `home-macros` shows Protein, Carbs and Fat in grams for the day.
- `session-reload` keeps the user signed in across a page reload.
- `signout` returns the app to the sign-in form and drops the day's numbers.
- `api-day` answers `GET /api/app/day` with the same totals the screen shows.

## How to get to it (user POV)

- Open the app URL and fill Email and Password, then choose `Sign in`.
- Reload the page while signed in.
- Choose `Sign out` at the top right.

## Driving it with verifier/drive.mjs

Preconditions: `verifier/start-app.sh` printed `READY`, `curl -s "$API_URL/health"` returns
`{"ok":true}`, and the browser profile is empty.

- **Sign in.** Run `node verifier/drive.mjs run '[["open","'"$APP_URL"'"],["fill","label=Email","pstack-verifier@example.com"],["fill","label=Password","pstack-verifier-local-only"],["click","role=button[name=\"Sign in\"]"],["text",".total-number"],["text",".left"],["screenshot","home.png"]]'`. The sign-in form is replaced by the `Calorie Tracker` header, a `Sign out` button and the home card.
- **Read the hero.** Run `node verifier/drive.mjs text '.total-number'` and `node verifier/drive.mjs text '.left'`. The total is `835` with the seed data and the goal line reads `of 2000 kcal goal`.
- **Read the macros.** Run `node verifier/drive.mjs text '.macro-value' --nth 0`. Protein, Carbs and Fat each render as a number of grams.
- **Reload.** Run `node verifier/drive.mjs reload` then `node verifier/drive.mjs text '.total-number'`. The app opens on home, not on the sign-in form.
- **Sign out.** Run `node verifier/drive.mjs click 'role=button[name="Sign out"]'` then `node verifier/drive.mjs text 'role=button[name="Sign in"]'`. The form is back.
- **API view.** Run `node verifier/drive.mjs signin "$API_URL" pstack-verifier@example.com pstack-verifier-local-only` then `node verifier/drive.mjs http GET "$API_URL/api/app/day" --token`. The body's `consumed_kcal` equals the number the screen showed.

## Gotchas

- The seed total is the sum of three entries (310, 105, 420 kcal) and only holds if the seed
  actually ran. A `0 kcal` home screen means the seed step did not run, not that the hero broke.
- The app is mounted under a slug path. Opening the app root without the trailing slug serves a
  404 or another checkout's bundle, and the sign-in form will look wrong.
- A reload drops the in-memory sheet state but keeps the session through `app/src/session.ts`.
  If the reload lands back on the sign-in form, the session storage is the fault, not the view.
- The Worker answers `/health` before the web bundle has finished building. Wait for `READY`
  before driving, or the first `open` races the build.
- Signing in twice in the same browser profile keeps both sessions alive; use `--profile` to
  isolate runs instead of clearing cookies by hand.
