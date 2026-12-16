# Account isolation and plan range

Two accounts never see each other's log. A second account reading, editing, deleting or restoring
the first account's entry gets an empty day and a `404`, never a cross-user write. And a free
account reads only the last 30 days: an older date is refused with `outside your plan's range` and
no price, while a paid account reads everything up to `pro_until`. This is the pair of guards a
leak would break, so it is the second feature to drive after sign-in.

## Sub-features

- `read-isolation` gives each account its own day totals and entries.
- `history-by-date` reads one named day, `GET /api/app/day?date=YYYY-MM-DD`, scoped to the caller.
- `history-summary` reads the day strip's week, `GET /api/app/days?days=7`, scoped to the caller.
- `write-isolation` refuses edit, delete and restore across accounts with `404`.
- `mcp-isolation` scopes every MCP tool to the token's user_id.
- `free-range` refuses a read older than the 30-day window.
- `free-range-clamp` answers a summary longer than 30 days with 30 rows, not a refusal.
- `pro-range` lets an account with `pro_until` in the future read further back.
- `no-price-in-errors` keeps upgrade text out of tool output.

## How to get to it (user POV)

- Sign in on the app as one account, read an entry id, then use a second account's session against
  the same routes.
- In an AI chat, ask for a day more than 30 days back while on the free plan.

## Driving it with verifier/drive.mjs

Preconditions: two app sessions, from `verifier/start-app.sh` alone. The seed account plus a
second sign-up made through the same Worker (`SIGNUP_OPEN` is set by the start script).

- **Own day first.** Run `node verifier/drive.mjs signin "$API_URL" pstack-verifier@example.com pstack-verifier-local-only` then `node verifier/drive.mjs http GET "$API_URL/api/app/day" --token`. Note the first `entries[].id` and the `consumed_kcal` (835 with the seed data).
- **Second account sees nothing.** Run `node verifier/drive.mjs http POST "$API_URL/sign-up/email" '{"email":"second@example.com","password":"second-local-only","name":"Second"}'`, sign in as that account with `--profile /tmp/second-drive`, then `node verifier/drive.mjs http GET "$API_URL/api/app/day" --token --profile /tmp/second-drive`. The day is empty and the total is `0`.
- **Second account cannot edit, delete or restore.** Run `node verifier/drive.mjs http PATCH "$API_URL/api/app/entries/<the first account's id>" '{"kcal":1}' --token --profile /tmp/second-drive`, the same call with `DELETE`, and `POST` on the `/restore` path. Each answers `404`.
- **First account is untouched.** Run `node verifier/drive.mjs http GET "$API_URL/api/app/day" --token` again. The total is still `835` and the entry is unchanged.
- **Free plan refuses an old day.** Run `node verifier/drive.mjs mcp-call "$API_URL" pstack-verifier@example.com pstack-verifier-local-only get_day '{"date":"2020-01-01"}'`. The tool errors with `outside your plan's range` and names the earliest date it will read; it contains no price and no upgrade link.
- **The app route refuses the same old day.** Run `node verifier/drive.mjs http GET "$API_URL/api/app/day?date=2020-01-01" --token`. It answers `403` with `outside your plan's range`, and a malformed date answers `400`.
- **Today is inside the range.** Run `node verifier/drive.mjs mcp-call "$API_URL" pstack-verifier@example.com pstack-verifier-local-only get_day '{}'`. The call succeeds with today's totals.
- **One day by date.** Run `node verifier/drive.mjs http GET "$API_URL/api/app/day?date=<today>" --token` twice, once with the date of the day read you already have. The `date`, totals and entries match the day read without a date, and yesterday comes back as its own (empty) day rather than today's food.
- **The week strip.** Run `node verifier/drive.mjs http GET "$API_URL/api/app/days?days=7" --token`. Seven rows come back oldest first, ending today, the days with nothing logged show `0` and `entry_count: 0`, and today's row matches the day read. Then ask for `?days=99` and count 30 rows: the free plan clamps, it does not refuse.
- **The second account's history.** Run the same two reads with `--profile /tmp/second-drive`. The week is seven zero rows and the day is empty, never the first account's food.
- **Scripted isolation.** `scripts/e2e-app.mjs` runs the app-route isolation checks, the dated day
  read, the week summary, the free-plan clamp and the native sign-in `Origin` guard (headerless
  native sign-in returns `200`, an untrusted `Origin` returns `403`), and `scripts/e2e-v1.mjs` runs
  the MCP ones, both writing `PASS` or `FAIL` lines under `proof/`.

## Gotchas

- The isolation check needs an entry id from the owning account, and ids are global to the
  database. Read the id from the day response of the owning session, never from the other account.
- `verifier/drive.mjs` keeps one session per `--profile` directory. Two accounts in one profile
  overwrite each other's token and the second read looks like a leak that is not there.
- The free plan window is today plus the 29 days before it, computed from the profile timezone.
  A date exactly 30 days back is already outside, so assert on the boundary the error names.
- The day read answers `400` for a date it cannot read: `2026-02-31` is not a calendar date, and
  tomorrow is not logged yet. Both use `Check the date format (YYYY-MM-DD).`
- The week summary answers `400` for `days=0`, a non-numeric count, and a negative count, and
  clamps anything larger instead. A summary row's `remaining_kcal` goes negative when the day went
  over the goal; that is the overshoot the hero shows, not a bug.
- `pro_until` is only set by a payment webhook. There is no local way to buy a plan, so a pro
  account is set up by writing `pro_until` in the local database, and that setup is part of the
  run you report rather than a quiet step.
- Error bodies for a cross-account write are `Entry not found`, not `Forbidden`. The routes
  deliberately do not reveal that the row exists.
- A `401` means the session, not the isolation: sign in again before reading the `404` as proof.
