#!/usr/bin/env node
// Exhaustive finite-state model checker for the calorie log.
//
// It mirrors, step for step, the guards that keep two users' food logs apart: the SQL
// predicates in `src/db.ts`, the app routes in `src/app-api.ts` and the MCP tools in
// `src/tools.ts`. Every reachable state of two concurrent users is explored by breadth-first
// search, and five invariants are checked on every state and on every read. Zero dependencies,
// Node 24 ESM, no network, no disk writes.
//
//   node formal/food-log-invariants.mjs                     check the model
//   node formal/food-log-invariants.mjs --verify-mutations   check it, then six broken variants
//
// Exit 0 means every reachable state obeys all five invariants and every broken variant is
// caught with a counterexample. Anything else exits 1. The bounds and the parts of the system
// the model leaves out are printed at the end of every run.

const DAY_MS = 86_400_000;
const UNDO_WINDOW_MS = 30_000;
const CATCH_ALL_AGE = 31_000;

// ---------------------------------------------------------------- calendar and clock
// `src/db.ts` localDate() formats an instant as YYYY-MM-DD in the user's IANA zone with
// Intl en-CA. Both zones in this model hold one fixed offset over the range the model touches
// (neither UTC nor Pacific/Kiritimati observes daylight saving), so offset arithmetic is exact.
const ZONE_OFFSET_MS = { UTC: 0, "Pacific/Kiritimati": 14 * 3_600_000 };

const BASE = Date.UTC(2024, 0, 1, 0, 0, 0);

// Four clock positions, each there for one reason:
//   0  UTC midnight on 1 January
//   1  14:00 UTC, Kiritimati (+14) has already rolled over to 2 January
//   2  UTC midnight on 2 January, the UTC rollover
//   3  30 seconds later, the last second of the undo window opened at 2
const TICKS = [BASE, BASE + 14 * 3_600_000, BASE + DAY_MS, BASE + DAY_MS + UNDO_WINDOW_MS];

const iso = (ms) => new Date(ms).toISOString();

function localDate(instantMs, timezone) {
  return new Date(instantMs + ZONE_OFFSET_MS[timezone]).toISOString().slice(0, 10);
}

function addDays(date, days) {
  const [y, m, d] = date.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d) + days * DAY_MS).toISOString().slice(0, 10);
}

// ---------------------------------------------------------------- users
const USERS = ["userA", "userB"];

// One surface per user, stamped exactly as the two entry points stamp it: an MCP client adds
// rows with source "mcp" and the AI's name (src/tools.ts passes the meta to addEntry), the
// Android app adds rows with source "app" (src/app-api.ts). Neither delete nor restore rewrites it.
const SURFACE = {
  userA: { timezone: "UTC", source: "mcp", from: "MCP as Claude" },
  userB: { timezone: "Pacific/Kiritimati", source: "app", from: "the Android app" },
};

// Both users are on the free plan (profile.pro_until is null), so the 30-day window applies to
// both. userA may keep two entries so a day total is a sum rather than one row; userB keeps one
// so every cross-user action still has a row to aim at. Paid plans are out of scope.
const BOUNDS = {
  entriesPerUser: { userA: 2, userB: 1 },
  addKcal: [100],
  updateKcal: [150],
  goals: [2000, 2500],
  readOffsets: [0, -1, -29, -30],
  summaryDays: [7, 30, 31],
  maxStates: 100_000,
};

const INVARIANTS = {
  I1: "per-user isolation: no read, update, delete or restore crosses user_id",
  I2: "day-total conservation: consumed is the active sum, remaining is goal minus consumed",
  I3: "undo lifecycle: the same row, restored whole, never duplicated, only inside 30 seconds",
  I4: "local_date pinning: stamped from the write instant, never rewritten",
  I5: "free-plan range: no read older than the 30-day window",
};

// ---------------------------------------------------------------- state
// A row holds what any statement in src/db.ts can change: an id, its owner, the source it was
// written with, the local_date stamped at insert, the kcal and the soft-delete age. `eaten_at`
// produced local_date at insert and no statement rewrites either one afterwards, so the pinned
// date stands for it and checkTransition proves it is never moved.
//
// The soft-delete age is collapsed to the three values a query can tell apart: just deleted,
// exactly at the window's edge (still restorable, `deleted_at >= now - 30s`), and past it.
// Nothing else about the age changes an outcome.
function initialState() {
  return {
    tick: 0,
    now: TICKS[0],
    nextId: 1,
    goals: { userA: 2000, userB: 2000 },
    rows: [],
  };
}

const canonAge = (age) => {
  if (age === null) return null;
  if (age === 0) return 0;
  return age <= UNDO_WINDOW_MS ? UNDO_WINDOW_MS : CATCH_ALL_AGE;
};

const keyOf = (state) =>
  JSON.stringify([
    state.tick,
    state.nextId,
    state.goals.userA,
    state.goals.userB,
    state.rows.map((row) => [row.id, row.uid, row.source, row.localDate, row.kcal, row.deletedAge]),
  ]);

const cloneState = (state) => ({
  tick: state.tick,
  now: state.now,
  nextId: state.nextId,
  goals: { ...state.goals },
  rows: state.rows.map((row) => ({ ...row })),
});

// ---------------------------------------------------------------- the model (mirrors src/)
// src/db.ts dayTotals: the day total is computed on read, never stored, and only rows with
// `deleted_at is null` for one (user_id, local_date) count.
function activeRows(state, userId, date, flags) {
  return state.rows.filter(
    (row) =>
      row.uid === userId &&
      row.localDate === date &&
      (flags.totalsCountDeleted ? true : row.deletedAge === null),
  );
}

function dayTotals(state, userId, date, flags) {
  const consumed = activeRows(state, userId, date, flags).reduce((sum, row) => sum + row.kcal, 0);
  return {
    date,
    goal_kcal: state.goals[userId],
    consumed_kcal: consumed,
    remaining_kcal: state.goals[userId] - consumed,
  };
}

const describeRow = (row) => {
  if (!row) return "no such entry";
  if (row.deletedAge === null) return `entry ${row.id} (${row.uid}, ${row.localDate}, ${row.kcal} kcal, active)`;
  const age = row.deletedAge === 0 ? "deleted just now" : row.deletedAge === UNDO_WINDOW_MS ? "deleted 30s ago" : "deleted more than 30s ago";
  return `entry ${row.id} (${row.uid}, ${row.localDate}, ${row.kcal} kcal, ${age})`;
};

// ---------------------------------------------------------------- actions
// Every action a user or the clock can take, from any state. Refused actions stay in the list so
// the checks see them: a refusal that changes something, or an acceptance that should have been
// refused, is a violation.
function actionsOf(state) {
  const actions = [];
  for (const userId of USERS) {
    const owned = state.rows.filter((row) => row.uid === userId).length;
    if (owned < BOUNDS.entriesPerUser[userId]) {
      for (const kcal of BOUNDS.addKcal) actions.push({ type: "add_entry", userId, kcal });
    }
    for (const id of [...new Set(state.rows.map((row) => row.id))]) {
      for (const kcal of BOUNDS.updateKcal) actions.push({ type: "update_entry", userId, id, kcal });
      actions.push({ type: "delete_entry", userId, id });
      actions.push({ type: "restore_entry", userId, id });
    }
    for (const offset of BOUNDS.readOffsets) actions.push({ type: "get_day", userId, offset });
    for (const days of BOUNDS.summaryDays) actions.push({ type: "get_days", userId, days });
    for (const kcal of BOUNDS.goals) actions.push({ type: "set_goal", userId, kcal });
  }
  if (state.tick < TICKS.length - 1) actions.push({ type: "advance_clock" });
  return actions;
}

// Apply one action. Returns the next state, whether it was accepted, the rows it touched (for the
// isolation check), what a read returned, and a one-line label for the counterexample trace.
function apply(state, action, flags) {
  switch (action.type) {
    case "add_entry": {
      const next = cloneState(state);
      const row = {
        id: next.nextId++,
        uid: action.userId,
        source: SURFACE[action.userId].source,
        localDate: localDate(next.now, flags.stampDateInUtc ? "UTC" : SURFACE[action.userId].timezone),
        kcal: action.kcal,
        deletedAge: null,
      };
      next.rows.push(row);
      return {
        state: next,
        ok: true,
        touched: [row],
        label: `${action.userId} add_entry(${action.kcal} kcal) from ${SURFACE[action.userId].from} -> entry ${row.id} on ${row.localDate}`,
      };
    }

    case "update_entry": {
      const row = state.rows.find(
        (candidate) =>
          candidate.id === action.id && candidate.uid === action.userId && candidate.deletedAge === null,
      );
      if (!row) return { state, ok: false, touched: [], label: `${action.userId} update_entry(${action.id}) refused` };
      const next = cloneState(state);
      const target = next.rows.find((candidate) => candidate.id === action.id && candidate.uid === action.userId);
      target.kcal = action.kcal;
      return {
        state: next,
        ok: true,
        touched: [target],
        label: `${action.userId} update_entry(${action.id}) -> ${action.kcal} kcal`,
      };
    }

    case "delete_entry": {
      const row = state.rows.find(
        (candidate) =>
          candidate.id === action.id && candidate.uid === action.userId && candidate.deletedAge === null,
      );
      if (!row) return { state, ok: false, touched: [], label: `${action.userId} delete_entry(${action.id}) refused` };
      const next = cloneState(state);
      const target = next.rows.find((candidate) => candidate.id === action.id && candidate.uid === action.userId);
      target.deletedAge = 0;
      return {
        state: next,
        ok: true,
        touched: [target],
        label: `${action.userId} delete_entry(${action.id}) -> soft deleted`,
      };
    }

    case "restore_entry": {
      // src/db.ts restoreEntry: id = ? and user_id = ? and deleted_at is not null
      // and deleted_at >= now - 30s. The row is flipped back, never copied.
      const row = state.rows.find(
        (candidate) =>
          candidate.id === action.id &&
          (flags.restoreIgnoresUser || candidate.uid === action.userId) &&
          candidate.deletedAge !== null &&
          (flags.restoreIgnoresWindow || candidate.deletedAge <= UNDO_WINDOW_MS),
      );
      if (!row) return { state, ok: false, touched: [], label: `${action.userId} restore_entry(${action.id}) refused` };
      const next = cloneState(state);
      const target = next.rows.find((candidate) => candidate.id === action.id && candidate.uid === row.uid);
      if (flags.restoreDuplicates) next.rows.push({ ...target, deletedAge: null });
      else target.deletedAge = null;
      return {
        state: next,
        ok: true,
        touched: [target],
        restored: {
          id: target.id,
          uid: target.uid,
          source: target.source,
          localDate: target.localDate,
          kcal: target.kcal,
          liveRows: next.rows.filter((candidate) => candidate.id === target.id).length,
        },
        label: `${action.userId} restore_entry(${action.id}) -> back on ${target.localDate}`,
      };
    }

    case "get_day": {
      const today = localDate(state.now, SURFACE[action.userId].timezone);
      const date = addDays(today, action.offset);
      const earliest = addDays(today, -29);
      // src/tools.ts assertInRange: a free user reads the last 30 days, today included.
      if (!flags.skipPlanRange && date < earliest) {
        return {
          state,
          ok: false,
          touched: [],
          read: { userId: action.userId, date, earliest, refused: true },
          label: `${action.userId} get_day(${date}) refused: before ${earliest}, the start of the free-plan window`,
        };
      }
      const totals = dayTotals(state, action.userId, date, flags);
      const entryIds = activeRows(state, action.userId, date, { totalsCountDeleted: false }).map((row) => row.id);
      return {
        state,
        ok: true,
        touched: [],
        read: { userId: action.userId, date, earliest, refused: false, totals, entryIds },
        label: `${action.userId} get_day(${date}) -> ${totals.consumed_kcal} eaten, ${totals.remaining_kcal} left`,
      };
    }

    // src/app-api.ts GET /api/app/days: one range, one profile read, every day in the window
    // present including empty ones. The span is clamped to the plan's ceiling (30 days free),
    // never refused, so the earliest day served is always the first day of the plan window.
    case "get_days": {
      const today = localDate(state.now, SURFACE[action.userId].timezone);
      const earliest = addDays(today, -29);
      const ceiling = flags.daysSkipClamp ? Number.MAX_SAFE_INTEGER : 30;
      const clamped = Math.min(action.days, ceiling);
      const from = addDays(today, -(clamped - 1));
      const days = [];
      for (let index = 0; index < clamped; index++) {
        const date = addDays(from, index);
        const rows = state.rows.filter(
          (row) =>
            (flags.daysIgnoreUser || row.uid === action.userId) &&
            row.localDate === date &&
            (flags.totalsCountDeleted ? true : row.deletedAge === null),
        );
        const consumed = rows.reduce((sum, row) => sum + row.kcal, 0);
        days.push({
          date,
          consumed_kcal: consumed,
          remaining_kcal: state.goals[action.userId] - consumed,
          entry_count: rows.length,
          rowIds: rows.map((row) => row.id),
        });
      }
      return {
        state,
        ok: true,
        touched: [],
        read: { kind: "days", userId: action.userId, earliest, requested: action.days, clamped, days },
        label:
          `${action.userId} get_days(days=${action.days}) -> ${clamped} day${clamped === 1 ? "" : "s"} from ${from} to ${today}` +
          `, ${days.reduce((sum, day) => sum + day.consumed_kcal, 0)} kcal eaten in the window`,
      };
    }

    case "set_goal": {
      const next = cloneState(state);
      next.goals[action.userId] = action.kcal;
      return { state: next, ok: true, touched: [], label: `${action.userId} set_goal(${action.kcal} kcal)` };
    }

    case "advance_clock": {
      const tick = state.tick + 1;
      const now = TICKS[tick];
      const delta = now - state.now;
      const next = cloneState(state);
      next.tick = tick;
      next.now = now;
      for (const row of next.rows) {
        if (row.deletedAge !== null) row.deletedAge = canonAge(row.deletedAge + delta);
      }
      return { state: next, ok: true, touched: [], label: `advance_clock -> ${iso(now)}` };
    }

    default:
      throw new Error(`unknown action ${action.type}`);
  }
}

// ---------------------------------------------------------------- invariants
// Checked on every reachable state. The totals are recomputed from the rows directly, with no
// call into the model's own query, so a broken query cannot vouch for itself.
function checkState(state, flags) {
  const problems = [];

  const seen = new Set();
  for (const row of state.rows) {
    if (seen.has(row.id)) problems.push({ invariant: "I3", detail: `entry ${row.id} exists twice in the log` });
    seen.add(row.id);
  }

  for (const userId of USERS) {
    const dates = new Set(state.rows.filter((row) => row.uid === userId).map((row) => row.localDate));
    for (const date of dates) {
      const owned = state.rows.filter((row) => row.uid === userId && row.localDate === date && row.deletedAge === null);
      const independent = owned.reduce((sum, row) => sum + row.kcal, 0);
      const totals = dayTotals(state, userId, date, flags);
      if (totals.consumed_kcal !== independent) {
        problems.push({
          invariant: "I2",
          detail: `${userId} on ${date}: the day total says ${totals.consumed_kcal} kcal but the active entries (${owned.map((row) => row.id).join(", ") || "none"}) sum to ${independent}`,
        });
      }
      if (totals.remaining_kcal !== totals.goal_kcal - totals.consumed_kcal) {
        problems.push({
          invariant: "I2",
          detail: `${userId} on ${date}: remaining ${totals.remaining_kcal} is not goal ${totals.goal_kcal} minus consumed ${totals.consumed_kcal}`,
        });
      }
    }
  }

  return problems;
}

// Checked on every action, because these are about what one user's request did to rows and what a
// read handed back. Each test restates the rule in its own words instead of reusing the model's
// query, so a mutated model cannot pass its own test.
function checkTransition(previous, action, result) {
  const problems = [];
  const rowBefore = (id) => previous.rows.find((row) => row.id === id);

  for (const row of result.touched) {
    if (row.uid !== action.userId) {
      problems.push({ invariant: "I1", detail: `${action.userId} touched ${describeRow(row)}, which belongs to ${row.uid}` });
    }
  }

  for (const row of result.state.rows) {
    const before = rowBefore(row.id);
    if (before && before.localDate !== row.localDate) {
      problems.push({ invariant: "I4", detail: `${action.type} moved entry ${row.id} from ${before.localDate} to ${row.localDate}` });
    }
  }

  if (action.type === "add_entry") {
    const expected = localDate(previous.now, SURFACE[action.userId].timezone);
    const row = result.state.rows.find((candidate) => !rowBefore(candidate.id));
    if (row && row.localDate !== expected) {
      problems.push({
        invariant: "I4",
        detail: `entry ${row.id} was written at ${iso(previous.now)}, which is ${expected} in ${SURFACE[action.userId].timezone}, and stamped ${row.localDate}`,
      });
    }
    if (row && row.source !== SURFACE[action.userId].source) {
      problems.push({
        invariant: "I1",
        detail: `entry ${row.id} was written from ${SURFACE[action.userId].from} and stamped source ${row.source}`,
      });
    }
  }

  if (action.type === "update_entry" || action.type === "delete_entry") {
    const row = rowBefore(action.id);
    if (row && row.uid === action.userId && result.ok !== (row.deletedAge === null)) {
      problems.push({
        invariant: "I3",
        detail: `${action.userId} ${action.type}(${action.id}) succeeded=${result.ok}, but the row was ${describeRow(row)}`,
      });
    }
  }

  if (action.type === "restore_entry") {
    const row = rowBefore(action.id);
    if (row && row.uid === action.userId) {
      const restorable = row.deletedAge !== null && row.deletedAge <= UNDO_WINDOW_MS;
      if (result.ok !== restorable) {
        problems.push({
          invariant: "I3",
          detail: `${action.userId} restore_entry(${action.id}) succeeded=${result.ok}, but the row was ${describeRow(row)}`,
        });
      }
    }
    if (result.ok && result.restored) {
      const restored = result.restored;
      const original = rowBefore(restored.id);
      if (!original) {
        problems.push({ invariant: "I3", detail: `restore returned entry ${restored.id}, which did not exist` });
      } else {
        if (restored.uid !== original.uid) {
          problems.push({ invariant: "I1", detail: `restore handed ${action.userId} entry ${restored.id} owned by ${restored.uid}` });
        }
        if (restored.localDate !== original.localDate) {
          problems.push({ invariant: "I3", detail: `restore moved entry ${restored.id} from ${original.localDate} to ${restored.localDate}` });
        }
        if (restored.kcal !== original.kcal) {
          problems.push({ invariant: "I3", detail: `restore changed entry ${restored.id} from ${original.kcal} to ${restored.kcal} kcal` });
        }
        if (restored.source !== original.source) {
          problems.push({ invariant: "I3", detail: `restore changed entry ${restored.id}'s source from ${original.source} to ${restored.source}` });
        }
        if (restored.liveRows !== 1) {
          problems.push({ invariant: "I3", detail: `restore left ${restored.liveRows} rows with id ${restored.id}` });
        }
      }
    }
  }

  if (action.type === "get_day" && result.read) {
    const read = result.read;
    if (read.date < read.earliest && read.refused !== true) {
      problems.push({
        invariant: "I5",
        detail: `${action.userId} read ${read.date}, before ${read.earliest}, the start of the free-plan window`,
      });
    }
    if (read.date >= read.earliest && read.refused === true) {
      problems.push({
        invariant: "I5",
        detail: `${action.userId} was refused ${read.date}, which is inside the free-plan window`,
      });
    }
    if (result.ok && read.totals) {
      const owned = previous.rows.filter(
        (row) => row.uid === action.userId && row.localDate === read.date && row.deletedAge === null,
      );
      const independent = owned.reduce((sum, row) => sum + row.kcal, 0);
      if (read.totals.consumed_kcal !== independent) {
        problems.push({
          invariant: "I2",
          detail: `${action.userId} read ${read.totals.consumed_kcal} kcal for ${read.date}, but the active entries sum to ${independent}`,
        });
      }
      if (read.totals.remaining_kcal !== read.totals.goal_kcal - read.totals.consumed_kcal) {
        problems.push({
          invariant: "I2",
          detail: `${action.userId} read remaining ${read.totals.remaining_kcal} against goal ${read.totals.goal_kcal} and consumed ${read.totals.consumed_kcal}`,
        });
      }
      for (const id of read.entryIds) {
        const row = rowBefore(id);
        if (!row || row.uid !== action.userId || row.deletedAge !== null || row.localDate !== read.date) {
          problems.push({ invariant: "I1", detail: `${action.userId} read ${describeRow(row)} in the entries for ${read.date}` });
        }
      }
      for (const row of owned) {
        if (!read.entryIds.includes(row.id)) {
          problems.push({
            invariant: "I2",
            detail: `${action.userId} read ${read.date} without entry ${row.id}, which is active that day`,
          });
        }
      }
    }
  }

  if (action.type === "get_days" && result.read) {
    const read = result.read;
    const today = localDate(previous.now, SURFACE[action.userId].timezone);
    const goal = result.state.goals[action.userId];
    const ceiling = Math.min(read.requested, 30);
    if (read.clamped !== ceiling) {
      problems.push({
        invariant: "I5",
        detail: `${action.userId} asked for ${read.requested} days and was served ${read.clamped}; the free plan serves at most 30`,
      });
    }
    if (read.days.length !== read.clamped) {
      problems.push({
        invariant: "I2",
        detail: `${action.userId} was served ${read.days.length} day rows for a ${read.clamped}-day window`,
      });
    }
    const expectedFirst = addDays(today, -(read.clamped - 1));
    if (read.days.length > 0 && read.days[0].date !== expectedFirst) {
      problems.push({
        invariant: "I5",
        detail: `${action.userId} was served a ${read.clamped}-day window starting ${read.days[0].date}, not ${expectedFirst}, the first day of the plan window`,
      });
    }
    if (read.days.some((day) => day.date < read.earliest)) {
      problems.push({
        invariant: "I5",
        detail: `${action.userId} was served ${read.days[0].date}, before ${read.earliest}, the start of the free-plan window`,
      });
    }
    for (const [index, day] of read.days.entries()) {
      if (day.date !== addDays(read.days[0].date, index)) {
        problems.push({
          invariant: "I2",
          detail: `${action.userId}'s day ${index} of the window is ${day.date}, which leaves a hole in ${read.days[0].date}..${today}`,
        });
      }
      const owned = previous.rows.filter(
        (row) => row.uid === action.userId && row.localDate === day.date && row.deletedAge === null,
      );
      const independent = owned.reduce((sum, row) => sum + row.kcal, 0);
      if (day.consumed_kcal !== independent) {
        problems.push({
          invariant: "I2",
          detail: `${action.userId}'s summary says ${day.consumed_kcal} kcal for ${day.date}, but the active entries (${owned.map((row) => row.id).join(", ") || "none"}) sum to ${independent}`,
        });
      }
      if (day.remaining_kcal !== goal - day.consumed_kcal) {
        problems.push({
          invariant: "I2",
          detail: `${action.userId}'s summary says ${day.remaining_kcal} left for ${day.date}, against goal ${goal} and consumed ${day.consumed_kcal}`,
        });
      }
      if (day.entry_count !== owned.length) {
        problems.push({
          invariant: "I2",
          detail: `${action.userId}'s summary counts ${day.entry_count} entries for ${day.date}, but ${owned.length} are active`,
        });
      }
      for (const id of day.rowIds) {
        const row = rowBefore(id);
        if (!row || row.uid !== action.userId || row.deletedAge !== null || row.localDate !== day.date) {
          problems.push({
            invariant: "I1",
            detail: `${action.userId} read ${describeRow(row)} inside the summary row for ${day.date}`,
          });
        }
      }
    }
  }

  return problems;
}

// ---------------------------------------------------------------- search
function traceOf(nodes, index, lastLabel) {
  const steps = [lastLabel];
  let cursor = index;
  while (cursor > 0) {
    steps.push(nodes[cursor].label);
    cursor = nodes[cursor].parent;
  }
  return steps.reverse();
}

function explore(flags) {
  const start = initialState();
  const nodes = [{ key: keyOf(start), state: start, parent: -1, label: null, depth: 0 }];
  const seen = new Set([nodes[0].key]);
  let transitions = 0;
  let deepest = 0;

  const startProblems = checkState(start, flags);
  if (startProblems.length > 0) return { states: 1, transitions: 0, problems: startProblems, trace: [], deepest: 0 };

  for (let index = 0; index < nodes.length; index++) {
    const node = nodes[index];
    for (const action of actionsOf(node.state)) {
      transitions++;
      const result = apply(node.state, action, flags);
      const problems = [...checkState(result.state, flags), ...checkTransition(node.state, action, result)];
      if (problems.length > 0) {
        return { states: nodes.length, transitions, problems, trace: traceOf(nodes, index, result.label), deepest };
      }
      const key = keyOf(result.state);
      if (seen.has(key)) continue;
      if (nodes.length >= BOUNDS.maxStates) {
        throw new Error(
          `stopped at ${BOUNDS.maxStates} states: the model outgrew its bounds, so a pass would not be exhaustive. Narrow BOUNDS or raise maxStates.`,
        );
      }
      const depth = node.depth + 1;
      seen.add(key);
      nodes.push({ key, state: result.state, parent: index, label: result.label, depth });
      if (depth > deepest) deepest = depth;
    }
  }

  return { states: nodes.length, transitions, problems: [], trace: [], deepest };
}

// ---------------------------------------------------------------- mutations
// Six broken variants of the same model. Each removes or weakens one guard from src/db.ts,
// src/app-api.ts or src/tools.ts, and the invariant named beside it must catch it. A variant that
// walks the whole state space clean means the invariant guarding it is not really being checked,
// so the run fails.
const MUTANTS = [
  {
    id: "M1",
    invariant: "I1",
    name: "restore drops the user_id filter",
    broken: "src/db.ts restoreEntry loses `and user_id = ?`",
    flags: { restoreIgnoresUser: true },
  },
  {
    id: "M2",
    invariant: "I2",
    name: "day totals count soft-deleted rows",
    broken: "src/db.ts dayTotals loses `and deleted_at is null`",
    flags: { totalsCountDeleted: true },
  },
  {
    id: "M3",
    invariant: "I3",
    name: "restore ignores the 30 second window",
    broken: "src/db.ts restoreEntry loses `and deleted_at >= ?`",
    flags: { restoreIgnoresWindow: true },
  },
  {
    id: "M4",
    invariant: "I3",
    name: "restore copies the row instead of clearing deleted_at",
    broken: "src/db.ts restoreEntry inserts a second row with the same id",
    flags: { restoreDuplicates: true },
  },
  {
    id: "M5",
    invariant: "I5",
    name: "a free plan reads any date",
    broken: "src/tools.ts assertInRange loses its `date < earliest` guard",
    flags: { skipPlanRange: true },
  },
  {
    id: "M6",
    invariant: "I4",
    name: "local_date is stamped in UTC, not the profile timezone",
    broken: "src/db.ts addEntry calls localDate(eatenAt, \"UTC\")",
    flags: { stampDateInUtc: true },
  },
  {
    id: "M7",
    invariant: "I1",
    name: "the week summary drops the user_id filter",
    broken: "src/db.ts listBetween loses `and user_id = ?` on the summary read",
    flags: { daysIgnoreUser: true },
  },
  {
    id: "M8",
    invariant: "I5",
    name: "the week summary is not clamped to the plan",
    broken: "src/app-api.ts GET /api/app/days serves `days` as asked instead of clamping to 30",
    flags: { daysSkipClamp: true },
  },
];

// ---------------------------------------------------------------- report
const pad = (text, spaces) => text.split("\n").map((line) => " ".repeat(spaces) + line).join("\n");

function printTrace(trace) {
  if (trace.length === 0) return;
  const lines = trace.map((step, position) => `${position + 1}. ${step}`).join("\n");
  process.stdout.write(pad(`counterexample in ${trace.length} step${trace.length === 1 ? "" : "s"}:\n${lines}\n`, 6));
  process.stdout.write("\n");
}

function run() {
  const verifyMutations = process.argv.includes("--verify-mutations");
  const users = USERS.map((userId) => `${userId} in ${SURFACE[userId].timezone}, logging from ${SURFACE[userId].from}`).join("\n         ");

  process.stdout.write("Food log invariants, exhaustive model check\n");
  process.stdout.write(`  users: ${users}\n`);
  process.stdout.write(
    `  bounds: ${TICKS.length} clock positions, up to ${BOUNDS.entriesPerUser.userA} entries for userA and ${BOUNDS.entriesPerUser.userB} for userB, ` +
      `add ${BOUNDS.addKcal.join("/")} kcal, edit ${BOUNDS.updateKcal.join("/")} kcal, goals ${BOUNDS.goals.join("/")}, ` +
      `read offsets ${BOUNDS.readOffsets.map((offset) => (offset === 0 ? "today" : String(offset))).join(", ")}, ` +
      `summary windows ${BOUNDS.summaryDays.join("/")} days\n\n`,
  );

  let failures = 0;

  const real = explore({});
  process.stdout.write(`real model: ${real.states} states, ${real.transitions} transitions, deepest path ${real.deepest} steps\n`);
  for (const [id, text] of Object.entries(INVARIANTS)) {
    const broken = real.problems.filter((problem) => problem.invariant === id);
    process.stdout.write(`  ${id} ${text}... ${broken.length === 0 ? "holds" : `${broken.length} violation(s)`}\n`);
  }
  if (real.problems.length > 0) {
    failures++;
    process.stdout.write("\nFAIL: the model breaks its own invariants\n");
    for (const problem of real.problems) process.stdout.write(`  ${problem.invariant}: ${problem.detail}\n`);
    printTrace(real.trace);
  } else {
    process.stdout.write(`\nPASS: all ${Object.keys(INVARIANTS).length} invariants hold on every reachable state\n`);
  }

  if (verifyMutations) {
    process.stdout.write("\nmutants: one broken guard each, every one must be caught\n");
    for (const mutant of MUTANTS) {
      const result = explore(mutant.flags);
      const caught = result.problems.find((problem) => problem.invariant === mutant.invariant);
      const missed = result.problems.length === 0;
      process.stdout.write(
        `  ${mutant.id} ${mutant.name} (${mutant.invariant})... ${missed ? "MISSED" : caught ? "caught" : "caught by the wrong invariant"}\n`,
      );
      process.stdout.write(pad(`breaks ${mutant.broken}\n`, 6));
      process.stdout.write(pad(`explored ${result.states} states before the first violation\n`, 6));
      if (!caught) {
        failures++;
        for (const problem of result.problems) process.stdout.write(pad(`${problem.invariant}: ${problem.detail}\n`, 6));
        printTrace(result.trace);
        continue;
      }
      process.stdout.write(pad(`${caught.invariant}: ${caught.detail}\n`, 6));
      printTrace(result.trace);
    }
    if (failures === 0) process.stdout.write(`\nPASS: all ${MUTANTS.length} mutants caught\n`);
  }

  process.stdout.write(
    "\nnot covered: paid plans (pro_until), macro sums, sign-in and auth, photo and barcode sources, " +
      "D1's own constraint enforcement, migrations, and timezones that observe daylight saving\n",
  );
  process.stdout.write(failures === 0 ? "\nOK\n" : "\nFAILED\n");
  process.exit(failures === 0 ? 0 : 1);
}

run();
