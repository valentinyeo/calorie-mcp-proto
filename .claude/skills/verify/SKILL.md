---
name: verify
description: Drive Calorie Tracker MCP (the Calorie Tracker app) the way a user does, across its four surfaces (web app, app REST API, MCP connector, Android build), and capture proof that a change works. Use before opening a PR, before closing a ticket Done, or when asked to verify or check Calorie Tracker end to end.
---

# Verify Calorie Tracker

Calorie Tracker is one Cloudflare Worker with one D1 database. A user signs in, sees calories
eaten today against a goal, and adds, edits, deletes and un-deletes food from the web app, from
the Android app, or from an AI chat connected over MCP. This skill drives those same paths and
records what the user saw.

Every build and test run in this skill happens on GitHub-hosted CI runners. Never run
`npm test`, `npm run app:build`, `tsc`, `wrangler dev` or Playwright on the shared VPS. On the
VPS, launch means reading a CI run and its artifact; on a machine where a local build is allowed,
launch means the start script below.

## Launch

`verifier/start-app.sh <dir> <port>` starts one checkout fully offline: dependencies, the local
D1 migrations, `wrangler dev`, the web bundle built against that Worker, and the seed account. It
prints `READY <slug>` and then four lines, `API_URL`, `APP_URL`, `SEED_EMAIL` and
`SEED_PASSWORD`. Nothing it does reaches production.

- On CI, `.github/workflows/pstack-verifier.yml` runs it twice, once on the pull request's base
  commit and once on its head commit, and hands both URL pairs to `verifier/verify.mjs`. Read its
  job summary for the verdict and for the two start logs.
- Launch is done when the log says `step: seed invented data` and then `READY <slug>`. A Worker
  that answers `/health` while the web bundle is still building is not ready.
- Each checkout mounts its app under its own slug so two instances share one app server and keep
  their real origins. Set `PSTACK_SLUG` and `PSTACK_APP_PORT` to keep instances apart.
- The seed account is invented and local only: `pstack-verifier@example.com`, password
  `pstack-verifier-local-only`, a 2000 kcal goal in Europe/London, three entries today.
- Teardown: `verifier/start-app.sh` traps its own exit and kills the Worker and app server it
  started, and writes both logs to `.verifier-run/`. Never kill by process name.

## Doctor

Run these before driving anything, and again whenever a result looks wrong.

- `curl -s "$API_URL/health"` returns `{"ok":true}` and the six tool names. Anything else means
  the Worker is not the one this run started.
- `curl -s -o /dev/null -w "%{http_code}" "$APP_URL"` returns `200`, and the page is the sign-in
  form, not a stale home screen.
- `verifier/wait-for-start.sh <deadline-seconds> <label> <log> <pid>...` reports whether every
  side reached `READY` or `FAILED`, so a dead starter ends the wait instead of eating the
  deadline.
- `git -C <dir> rev-parse --short HEAD` matches the commit you meant to verify. Driving the wrong
  commit is the most expensive failure in this repo.
- Never drive an instance this run did not start. A shared instance belongs to someone else.

## Drive

`verifier/drive.mjs` is the driving tool. It uses the Playwright already in `package.json` and
talks to the local API and MCP endpoint the way a user's AI chat does.

- One sequence in one browser: `node verifier/drive.mjs run '[["open","'"$APP_URL"'"],["fill","label=Email","pstack-verifier@example.com"],["fill","label=Password","pstack-verifier-local-only"],["click","role=button[name=\"Sign in\"]"],["text",".total-number"],["screenshot","home.png"]]'`
- One action per call on the stored session: `node verifier/drive.mjs click 'role=button[name="Add food"]'`, then `node verifier/drive.mjs text '.row-kcal'`.
- Stable handles in this app: `label=Email`, `label=Password`, `role=button[name="Sign in"]`,
  `[aria-label="Add food"]` for the round add button, `.total-number`, `.left` for calories left,
  `.row-kcal` for a ledger row, `role=button[name="Save entry"]` and `[aria-label="Edit entry form"]`.
- API: `node verifier/drive.mjs signin "$API_URL" pstack-verifier@example.com pstack-verifier-local-only`, then `node verifier/drive.mjs http GET "$API_URL/api/app/day" --token`.
- MCP: `node verifier/drive.mjs mcp-tools "$API_URL" pstack-verifier@example.com pstack-verifier-local-only`, then `node verifier/drive.mjs mcp-call "$API_URL" pstack-verifier@example.com pstack-verifier-local-only add_entry '{"name":"Greek yoghurt","kcal":120}'`.
- The journeys live in `features/`. Read the matching file before driving, and drive the entry
  point the feature file lists, not a convenient one.
- `docs/feature-map.md` is the repo's own table of every user-facing feature and the source
  paths that own it. A change to any of those paths puts that feature in the pull request's
  verification run.

## Evidence

- Capture the action and the state that follows it, not only the final screen: the click, the
  resulting row, and the changed total.
- `node scripts/e2e-app.mjs` writes `proof/app-api.txt` with one `PASS` or `FAIL` line per app
  route, including the account-isolation check.
- `node scripts/e2e-app-ui.mjs` writes `proof/app-ui.txt` and a screenshot at `proof/home-c.png`,
  plus a `-after.png` for the post-edit state. It drives the same bundle Capacitor puts in the APK.
- `node scripts/e2e-v1.mjs` writes `proof/e-v1-e2e.txt` with the scripted OAuth 2.1 pass and every
  MCP tool.
- `.github/workflows/android.yml` uploads the APK and the app proofs as artifacts. Link the
  artifact, not a local path, in a ticket comment or PR body.
- `.github/workflows/android-kotlin.yml` proves the native Kotlin app in `android-app/`: its
  `kotlin-emulator-proof` job runs `scripts/kotlin-emulator-proof.sh` on an Android 14 emulator
  and uploads a screenshot of the signed-in day screen plus a PASS/FAIL log as the
  `kotlin-emulator-proof` artifact. Recipe: `features/native-kotlin-android.md`.
- A proof names the commit, the URL and the account it used. Mocks only where production already
  isolates the system: there is no live Google, Play or paid-AI call in any of these paths.
- Unit tests are not proof. A green `pstack-verifier` run is not proof either until you read what
  the verifier drove.

## Cleanup

- Kill only the processes this run started. `verifier/start-app.sh` and every script it launches
  are started by it, so stopping that shell stops them.
- Remove scratch state you created: `.verifier-run/`, `dist-app/`, and the browser profile under
  `/tmp/pstack-drive-profile` when you set one.
- Keep the evidence. `proof/` files and screenshots are the proof and survive teardown; do not
  delete them during cleanup, and do not commit a fresh transcript unless the change is about it.
- Leave the local D1 database alone unless the run created it; `.wrangler/` is ignored by git.

## Helpers

- `verifier/start-app.sh <dir> <port>` starts one checkout and prints the URLs and the account.
- `verifier/drive.mjs` drives browser, app HTTP and MCP. `--profile`, `--nth`, `--token` and
  `--scratch` change where the session, the match and the screenshots go.
- `verifier/seed.mjs <api-url>` re-seeds the invented account. It is idempotent: if today already
  has entries it does nothing.
- `verifier/verify.mjs` is the pstack verifier orchestrator: it picks the features a diff
  touches, starts both commits, gives the verifier the rows from `docs/feature-map.md`, and turns
  the answer into `PASS`, `PASS+NOTES` or `FAIL`.
- `scripts/browser-sim.mjs` and `scripts/device-proof.sh` reach a real device or a simulated one
  when an APK proof needs hardware; both run on CI, never here.
- `scripts/kotlin-emulator-proof.sh` and `scripts/kotlin-seed.mjs` run the native Kotlin app's
  Compose UI test against a Worker on the CI runner; both run on CI, never here.
