# Calorie Tracker verification map

This directory is the maintained source for proving Calorie Tracker's user-facing behavior. Read
this index before driving the app, then follow the matching feature file as the recipe. The
repo's own table of every feature and the source paths that own it is `docs/feature-map.md`;
this folder adds the steps and the traps for the ones worth driving first.

## Baseline preconditions

- One checkout is started by `verifier/start-app.sh <dir> <port>`, which prints `READY <slug>`
  and the `API_URL`, `APP_URL`, `SEED_EMAIL` and `SEED_PASSWORD` lines. Read the variables from
  that output, not from memory.
- The seed account is invented and local only: `pstack-verifier@example.com`, password
  `pstack-verifier-local-only`, 2000 kcal goal in Europe/London, three entries today.
- The run touches nothing outside the machine: no wrangler deploy, no remote database, no live
  Google, Play or paid-AI call.
- Every build and test in this map runs on GitHub-hosted runners. The shared VPS never builds,
  starts the Worker or runs Playwright.
- Never drive an instance this run did not start.

## Driving conventions

- Start every recipe from the baseline state unless its preconditions say otherwise.
- Prefer the stable handles the app already has: `label=Email`, `label=Password`,
  `role=button[name="Sign in"]`, `[aria-label="Add food"]`, `.total-number`, `.left`,
  `.row-kcal`, `[aria-label="Add food form"]`, `role=button[name="Add to log"]`.
- One browser session per `run` call, because form input does not survive a reload.
- Restore the seed data with `verifier/seed.mjs` after a recipe that deletes an entry, and
  do not delete `proof/` artifacts during cleanup.
- Treat every command as literal. Keep the quoted names and flags unchanged.

## Proof and skip reporting

- Capture the action and the state that follows it, not only the final screen.
- UI proof is a screenshot plus the text a user reads, saved under `proof/`.
- API proof is the route, the status and the body, from `node verifier/drive.mjs http`.
- MCP proof is the tool name, the arguments and the JSON the tool returned.
- Name the commit, the URL and the account with every artifact.
- Report an unreachable entry point with the command that failed and the unmet precondition. Do
  not report a skipped entry point as verified through a different path.

## Features

| File | Feature | Surfaces |
|---|---|---|
| `features/sign-in-and-home.md` | Sign in, today's total against the goal, session survives a reload | web app, app API |
| `features/add-edit-delete-undo.md` | Add, edit, delete and undo a food | web app, app API |
| `features/mcp-ai-logging.md` | An AI chat reads and changes the log over MCP | MCP endpoint, app API |
| `features/account-isolation-and-plan-range.md` | One account cannot touch another's log, and the free plan stops at 30 days | app API, MCP endpoint |
| `features/native-kotlin-android.md` | The native Kotlin app: Google and email sign-in, day strip, hero, add, delete and undo on an emulator | Android build, app API |

Each feature file uses exactly four H2 sections: `Sub-features`, `How to get to it (user POV)`,
`Driving it with verifier/drive.mjs`, and `Gotchas`.
