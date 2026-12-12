import * as z from "zod";

import type { Auth } from "./auth.js";
import {
  addDays,
  addEntry,
  dayTotals,
  deleteEntry,
  earliestReadableDate,
  getEntry,
  getProfile,
  listBetween,
  localDate,
  maxSummaryDays,
  planIsActive,
  planRangeMessage,
  restoreEntry,
  updateEntry,
} from "./db.js";

// The app talks to the same per-user food log as the MCP tools. Auth is the Bearer
// session token issued at /sign-in/email; nothing here trusts a user id from the body.
const input = z.object({
  name: z.string().trim().min(1).max(200),
  kcal: z.number().int().min(0).max(20000),
  portion_text: z.string().max(120).optional(),
}).strict();
const idSchema = z.coerce.number().int().positive().max(Number.MAX_SAFE_INTEGER);

const reply = (body: unknown, status = 200) =>
  Response.json(body, { status, headers: { "cache-control": "no-store" } });

const DATE_SHAPE = /^\d{4}-\d{2}-\d{2}$/;
const DATE_MESSAGE = "Check the date format (YYYY-MM-DD).";
const DAYS_LIMIT_MESSAGE = "Check the number of days: a whole number of 1 or more.";
const DEFAULT_SUMMARY_DAYS = 7;

// A day the app may read: a real calendar date (2026-02-31 is not one) that is not in the
// future. Returns null for anything else, so the route answers 400 instead of guessing.
function readDate(raw: string | null, today: string): string | null {
  if (raw === null) return today;
  if (!DATE_SHAPE.test(raw)) return null;
  if (addDays(raw, 0) !== raw) return null;
  if (raw > today) return null;
  return raw;
}

// How many days one summary may span. Defaults to a week, refuses a value it cannot read, and
// clamps to the plan's ceiling rather than failing: a longer request is answered, not denied.
function readDays(raw: string | null, ceiling: number): number | null {
  if (raw === null) return DEFAULT_SUMMARY_DAYS;
  if (!/^\d{1,3}$/.test(raw)) return null;
  const requested = Number(raw);
  if (requested < 1) return null;
  return Math.min(requested, ceiling);
}

export async function appApi(request: Request, auth: Auth, db: D1Database): Promise<Response> {
  const session = await auth.api.getSession({ headers: request.headers });
  const userId = session?.user?.id;
  if (!userId) return reply({ error: "Sign in again to see your log." }, 401);

  const url = new URL(request.url);
  const profile = await getProfile(db, userId);
  const today = localDate(new Date(), profile.timezone);
  const dayAt = async (date: string) => ({
    ...await dayTotals(db, userId, date),
    timezone: profile.timezone,
    entries: (await listBetween(db, userId, date, date)).reverse(),
  });
  const day = async () => dayAt(today);
  const earliest = earliestReadableDate(profile, profile.timezone);

  // One range query plus the profile read already in hand: no per-day statement.
  const days = async (count: number) => {
    const from = addDays(today, -(count - 1));
    const entries = await listBetween(db, userId, from, today);
    const eaten = new Map<string, { kcal: number; count: number }>();
    for (const entry of entries) {
      const bucket = eaten.get(entry.local_date) ?? { kcal: 0, count: 0 };
      bucket.kcal += entry.kcal;
      bucket.count += 1;
      eaten.set(entry.local_date, bucket);
    }
    const rows = Array.from({ length: count }, (_, offset) => {
      const date = addDays(from, offset);
      const consumed = eaten.get(date)?.kcal ?? 0;
      return {
        date,
        consumed_kcal: consumed,
        remaining_kcal: profile.daily_goal_kcal - consumed,
        entry_count: eaten.get(date)?.count ?? 0,
      };
    });
    return { timezone: profile.timezone, goal_kcal: profile.daily_goal_kcal, days: rows };
  };

  try {
    if (url.pathname === "/api/app/day" && request.method === "GET") {
      const date = readDate(url.searchParams.get("date"), today);
      if (date === null) return reply({ error: DATE_MESSAGE }, 400);
      if (!planIsActive(profile) && date < earliest) {
        return reply({ error: planRangeMessage(earliest) }, 403);
      }
      return reply({ day: await dayAt(date) });
    }
    if (url.pathname === "/api/app/day") return reply({ error: "Method not allowed" }, 405);
    if (url.pathname === "/api/app/days") {
      if (request.method !== "GET") return reply({ error: "Method not allowed" }, 405);
      const count = readDays(url.searchParams.get("days"), maxSummaryDays(profile));
      if (count === null) return reply({ error: DAYS_LIMIT_MESSAGE }, 400);
      return reply(await days(count));
    }
    if (url.pathname === "/api/app/entries" && request.method === "POST") {
      const entry = await addEntry(db, userId, input.parse(await request.json()), {
        clientName: "Android",
        source: "app",
      });
      return reply({ day: await day(), entry }, 201);
    }
    if (url.pathname === "/api/app/entries") return reply({ error: "Method not allowed" }, 405);

    const match = /^\/api\/app\/entries\/(\d+)(\/restore)?$/.exec(url.pathname);
    if (!match) return reply({ error: "Not found" }, 404);
    const id = idSchema.parse(match[1]);

    if (match[2] && request.method === "POST") {
      const entry = await restoreEntry(db, userId, id);
      if (!entry) return reply({ error: "That entry cannot be restored." }, 404);
      return reply({ day: await day(), entry });
    }
    if (match[2]) return reply({ error: "Method not allowed" }, 405);
    if (request.method !== "PATCH" && request.method !== "DELETE") {
      return reply({ error: "Method not allowed" }, 405);
    }
    if (!await getEntry(db, userId, id)) return reply({ error: "Entry not found" }, 404);
    const entry = request.method === "DELETE"
      ? await deleteEntry(db, userId, id)
      : await updateEntry(db, userId, id, input.partial().parse(await request.json()));
    return reply({ day: await day(), entry });
  } catch (error) {
    if (error instanceof z.ZodError || error instanceof SyntaxError) {
      return reply({ error: "Check the food name, calories and portion." }, 400);
    }
    throw error;
  }
}
