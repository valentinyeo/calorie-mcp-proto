---
name: food-log-formal-verify
description: Model check the calorie log's five hard invariants (per-user isolation, day-total conservation, the 30 second undo, local_date pinning and the free-plan range) over every reachable state of two concurrent users. Use after changing src/db.ts, src/app-api.ts or src/tools.ts, when a change touches a user_id filter, a day total, the delete or restore path, local_date, or the plan range, or when asked to prove the food log cannot leak or miscount.
---

# Food log formal verification

A test checks the cases someone thought to write. This check runs every order of steps that two
users and the clock can produce inside stated bounds, and stops on the first state where the food
log would leak, miscount or duplicate. It is the guard on the part of this repo where a bug harms
users and tests rarely reach: the log is behind auth, three surfaces write it, and the damage from
a wrong `user_id` filter is invisible until someone sees another person's food.

The checker is `formal/food-log-invariants.mjs`, plain Node.js ESM with no dependencies, no
network and no disk writes. `sync commit: 7233a7e` is the commit at which this description of the
code was last confirmed true.

## What it covers

| File | What the model mirrors |
|---|---|
| `src/db.ts` | `localDate`, `addDays`, `dayTotals`, `listBetween`, `addEntry`, `getEntry`, `updateEntry`, `deleteEntry`, `restoreEntry`, including every `user_id = ?` and `deleted_at is null` predicate, plus the plan helpers `planIsActive`, `earliestReadableDate` and `maxSummaryDays` |
| `src/app-api.ts` | the app's day read (`GET /api/app/day?date=`), the multi-day summary (`GET /api/app/days?days=`) and the entry add, edit, delete and restore routes, and the fact that no route trusts a user id from the body |
| `src/tools.ts` | `assertInRange` and the six tools' scoping: the day read, the range read, add, update, delete and `set_goal` |

What it does not cover: paid plans (`pro_until`), macro sums, sign-in and OAuth, the photo and
barcode sources, D1's own constraint enforcement, migrations, and timezones that observe daylight
saving. The run prints this list again at the end.

## The five invariants

1. **Per-user isolation.** No read, update, delete or restore ever crosses `user_id`. One account
   cannot see, change or bring back another account's row.
2. **Day-total conservation.** A day's `consumed_kcal` is exactly the sum of that user's entries
   for that date that are not soft deleted, and `remaining_kcal` is `goal_kcal - consumed_kcal`.
   The multi-day summary obeys the same rule row by row: its `consumed_kcal`, `remaining_kcal`
   and `entry_count` agree with the day read for that date, its days are consecutive and end
today, and a day with nothing logged is a zero row rather than a missing one.
3. **Undo lifecycle.** A restore only succeeds on a soft-deleted row inside the 30 second window,
   brings back the same row with its id, date, kcal and source, and never creates a duplicate or
   revives an already active row.
4. **`local_date` pinning.** Each row's `local_date` is the write instant's date in the profile
   timezone, and nothing moves it afterwards. An entry logged late at night stays on that day when
   UTC rolls over.
5. **Free-plan range.** A free account reads the last 30 days, today included. Anything earlier is
   refused, and a refusal inside the window is itself a fault. The multi-day summary is clamped
   instead of refused: 7 days is served exactly, 99 days is served as the 30 the plan allows, and
the window always starts on the first day the plan may read.

## Bounds and assumptions

- Two users: userA in `UTC` logging over MCP as Claude, userB in `Pacific/Kiritimati` logging from
  the Android app. Neither zone observes daylight saving, so fixed UTC offsets are exact.
- Both are on the free plan, so invariant 5 applies to both.
- userA keeps up to two entries so a day total is a sum, userB one so cross-user actions always
  have a row to aim at. Adding stops at that bound.
- Four clock positions: UTC midnight, 14:00 UTC with Kiritimati already on the next day, the UTC
  rollover, and 30 seconds after it, which is the last second of the undo window.
- kcal is added at 100 and edited to 150, which makes a two-row day total differ from a one-row
  one. Goals are 2000 and 2500. Reads ask for today, yesterday, 29 days back and 30 days back.
  Summary reads ask for 7 days, 30 days and 31 days, so the default week and both sides of the
  clamp are covered.
- A soft delete's age collapses to three values a query can tell apart: just now, exactly 30
  seconds (still restorable), and past 30 seconds.
- The search stops and fails at 100,000 states rather than reporting a pass it did not finish.
  A state count near that bound means the bounds need narrowing, not that the model is slow.

## Running it

- On GitHub: `.github/workflows/formal-verify.yml` runs both commands on `ubuntu-24.04` with Node
  24, on every pull request and every push to `main`, capped at 10 minutes. Read that job's log.
- Never run it on the shared VPS to prove a change: all execution belongs on GitHub-hosted
  runners. Checking that the file parses, `node --check formal/food-log-invariants.mjs`, is the
  only local step.
- `node formal/food-log-invariants.mjs` checks the real model and prints the state count, the
  deepest path and one line per invariant.
- `node formal/food-log-invariants.mjs --verify-mutations` also runs eight broken variants, one per
  removed guard, and requires every one of them to be caught. A variant that walks the whole state
  space clean means that invariant is not really being checked, and the run fails.

## Reading a counterexample

The run prints the first violation, the invariant it breaks, the sentence-level reason, and the
shortest sequence of user steps that reaches it, one numbered step per line, oldest first. Each
step names the user, the action, the arguments and what the action returned or refused. If the
step that broke the rule is a refusal or an acceptance, the line says which and why.

- A violation reported against the *real* model is a finding in the code, not in the model. Report
  it with the trace and the path it touches. Never narrow an invariant until the check passes.
- A violation reported only against a *mutant* is the check working. The trace shows the exact
  sequence a user would need to hit that bug.
- A failure that says the model outgrew its bounds is a modelling problem: narrow `BOUNDS`, never
  the invariant.

## The history routes the week strip reads

Slice 2 added two reads to `src/app-api.ts`, and the model checks both:

- `GET /api/app/day?date=YYYY-MM-DD` reads one day. The date defaults to today in the profile
  timezone, a malformed or future date answers `400`, and a date before the plan window answers
  `403` with `outside your plan's range`. That is invariant 5 on the app surface, the same guard
  `assertInRange` holds for the MCP tools.
- `GET /api/app/days?days=N` reads `N` days ending today as one range query. The model treats the
  clamp as the guard it is: the span may not exceed the plan's ceiling, the served window must
  start on the plan window's first day, and every row must agree with that user's active entries
  alone. Dropping the `user_id` filter (mutant M7) and dropping the clamp (mutant M8) are both
  caught.

## Keeping it in step

Run `/maintain-formal-verification-skill` after any change to `src/db.ts`, `src/app-api.ts` or
`src/tools.ts` that shipped without rechecking this file, and before closing a ticket Done in that
area. Move the sync commit forward only after confirming the checker still describes the code at
the new commit. If the change adds a new guard, add the matching mutant so the guard is tested in
the direction that catches its removal.
