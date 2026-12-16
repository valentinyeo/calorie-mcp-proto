// Android app shared-log proof for SOFT-1274.
// Scripted OAuth 2.1 (DCR + PKCE + consent) for two users, then every MCP tool, then an
// isolation check: user B must not read, edit or delete user A's entries.
//   node scripts/e2e-v1.mjs            # local worker on 127.0.0.1:8787 by default
//   BASE=https://... node scripts/e2e-v1.mjs
// Tokens, passwords and codes are redacted before anything is written to proof/.
import { writeFileSync, mkdirSync } from "node:fs";

import { makeConnector } from "./lib/oauth.mjs";

const BASE = process.env.BASE ?? "http://127.0.0.1:8787";
const REDIRECT = "dev.calorie.tracker://oauth/callback";
const APP_ORIGIN = process.env.APP_ORIGIN ?? "https://localhost";
const PROOF = process.env.PROOF ?? "proof/app-api.txt";

const lines = [`SOFT-1274 Android shared-log proof. Base ${BASE}. Run at ${new Date().toISOString()}.`];
const secrets = new Set();
const redact = (s) => [...secrets].reduce((t, v) => t.split(v).join("<redacted>"), s);
const log = (...a) => {
  const s = a.map((x) => (typeof x === "string" ? x : JSON.stringify(x, null, 2))).join(" ");
  lines.push(s);
  console.log(redact(s));
};

let failures = 0;
const check = (ok, label, detail) => {
  if (!ok) failures++;
  log(`${ok ? "PASS" : "FAIL"}: ${label}${detail === undefined ? "" : " -> " + JSON.stringify(detail)}`);
};

const connect = makeConnector({ base: BASE, check, log, secrets });

const payload = (response) => JSON.parse(response.body.result.content[0].text);
let id = 1;

// The app signs in with email and password and keeps the session token the bearer plugin
// returns in set-auth-token. This is the exact request the Android WebView makes.
const appSignIn = async (email, password) => {
  const response = await fetch(BASE + "/sign-in/email", {
    method: "POST",
    headers: { "content-type": "application/json", origin: APP_ORIGIN },
    body: JSON.stringify({ email, password }),
  });
  const json = await response.json().catch(() => ({}));
  const token = response.headers.get("set-auth-token") ?? json.token;
  if (token) secrets.add(token);
  check(response.status === 200 && !!token, "app email sign-in returns a session token", response.status);
  check(response.headers.get("access-control-allow-origin") === APP_ORIGIN,
    "app sign-in is allowed from the WebView origin", response.headers.get("access-control-allow-origin"));
  check((response.headers.get("access-control-expose-headers") ?? "").includes("set-auth-token"),
    "the session token header is exposed to the WebView");
  return token;
};

const a = await connect("app-a");
const b = await connect("app-b");
const aToken = await appSignIn(a.email, a.password);
const bToken = await appSignIn(b.email, b.password);

const nativeSignIn = await fetch(BASE + "/sign-in/email", {
  method: "POST",
  headers: { "content-type": "application/json" },
  body: JSON.stringify({ email: a.email, password: a.password }),
});
const nativeToken = nativeSignIn.headers.get("set-auth-token") ?? (await nativeSignIn.json().catch(() => ({}))).token;
if (nativeToken) secrets.add(nativeToken);
check(nativeSignIn.status === 200 && !!nativeToken,
  "native sign-in without Origin, Cookie or Sec-Fetch-Site succeeds", nativeSignIn.status);

const spoofedSignIn = await fetch(BASE + "/sign-in/email", {
  method: "POST",
  headers: { "content-type": "application/json", origin: "https://evil.example" },
  body: JSON.stringify({ email: a.email, password: a.password }),
});
check(spoofedSignIn.status === 403, "sign-in rejects an untrusted Origin", spoofedSignIn.status);

// Preflight for the app's JSON calls: Capacitor serves the bundle from https://localhost,
// so every API call with an Authorization header is a cross-origin preflight.
let preflight = await fetch(BASE + "/api/app/entries", {
  method: "OPTIONS",
  headers: {
    origin: APP_ORIGIN,
    "access-control-request-method": "POST",
    "access-control-request-headers": "authorization,content-type",
  },
});
check(preflight.status === 204
  && preflight.headers.get("access-control-allow-origin") === APP_ORIGIN
  && (preflight.headers.get("access-control-allow-headers") ?? "").includes("authorization"),
  "CORS preflight allows the app to POST JSON with a bearer token", preflight.status);

const api = async (token, path, method = "GET", body) => {
  const response = await fetch(BASE + "/api/app/" + path, {
    method,
    headers: { "content-type": "application/json", ...(token ? { authorization: `Bearer ${token}` } : {}) },
    ...(body === undefined ? {} : { body: JSON.stringify(body) }),
  });
  return { status: response.status, body: await response.json(), headers: response.headers };
};
const tool = async (name, args) => payload(await a.rpc("tools/call", { name, arguments: args }, id++));
await a.rpc("initialize", { protocolVersion: "2025-06-18", capabilities: {}, clientInfo: { name: "app-proof", version: "1" } }, id++);

check((await api(null, "day")).status === 401, "anonymous app read denied");
check((await api("not-a-session", "day")).status === 401, "a forged bearer token cannot read the log");
check((await api(null, "entries", "POST", { name: "No", kcal: 1 })).status === 401, "anonymous app write denied");

const fromMcp = await tool("add_entry", { name: "Porridge from MCP", kcal: 350, portion_text: "1 bowl" });
let result = await api(aToken, "day");
check(result.status === 200 && result.body.day.entries[0].id === fromMcp.entry.id && result.body.day.consumed_kcal === 350,
  "an entry added from Claude (MCP) shows on the app's home day", { total: result.body.day.consumed_kcal });
check(result.body.day.timezone === "Europe/London" && result.body.day.remaining_kcal === 1650,
  "app home gets today's goal and calories left from the server");
check(result.body.day.entries[0].source === "mcp" && result.body.day.entries[0].client_name !== null,
  "the MCP entry keeps its source and client label");
check(result.body.day.entries[0].portion_text === "1 bowl", "the portion is shown with the entry");

const added = await api(aToken, "entries", "POST", { name: "Banana", kcal: 105, portion_text: "1 medium" });
const foodId = added.body.entry?.id;
check(added.status === 201 && added.body.day.entries[0].id === foodId && added.body.entry.source === "app",
  "text add from the app saves with app source and newest-first order");
for (const bad of [{ name: "", kcal: 10 }, { name: "Food", kcal: -1 }, { name: "Food", kcal: 1.2 }, { name: "Food", kcal: 20001 }, { name: "Food", kcal: 1, user_id: "other" }]) {
  check((await api(aToken, "entries", "POST", bad)).status === 400, "invalid food rejected: " + JSON.stringify(bad));
}
check((await api(bToken, "day")).body.day.entries.length === 0, "another account cannot read the first account's log");
check((await api(bToken, `entries/${foodId}`, "PATCH", { kcal: 1 })).status === 404, "cross-account edit denied");
check((await api(bToken, `entries/${foodId}`, "DELETE")).status === 404, "cross-account delete denied");

const changed = await api(aToken, `entries/${fromMcp.entry.id}`, "PATCH", { kcal: 400, portion_text: "1 big bowl" });
check(changed.status === 200 && changed.body.entry.kcal === 400, "edit from the app saves");
let shared = await tool("get_day", {});
check(shared.entries.some((entry) => entry.id === fromMcp.entry.id && entry.kcal === 400 && entry.portion_text === "1 big bowl"),
  "the app's edit is visible through real MCP");

const deleted = await api(aToken, `entries/${fromMcp.entry.id}`, "DELETE");
check(deleted.status === 200 && deleted.body.day.consumed_kcal === 105, "delete updates today's total");
check(!(await tool("get_day", {})).entries.some((entry) => entry.id === fromMcp.entry.id), "MCP no longer sees the deleted entry");
check((await api(bToken, `entries/${fromMcp.entry.id}/restore`, "POST", {})).status === 404, "cross-account undo denied");
const restored = await api(aToken, `entries/${fromMcp.entry.id}/restore`, "POST", {});
check(restored.status === 200 && restored.body.entry.id === fromMcp.entry.id
  && restored.body.entry.source === "mcp" && restored.body.entry.eaten_at === fromMcp.entry.eaten_at,
  "undo restores the same entry with its source and original time");
check((await api(aToken, `entries/${fromMcp.entry.id}/restore`, "POST", {})).status === 404, "double undo cannot duplicate a food");
shared = await tool("get_day", {});
check(shared.entries.length === 2 && shared.consumed_kcal === 505, "MCP sees the restored entry exactly once", { entries: shared.entries.length, consumed: shared.consumed_kcal });

const dayCount = (date, days) => {
  const [y, m, d] = date.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d) + days * 86_400_000).toISOString().slice(0, 10);
};

// CAMC-2 history routes: one day by date, and the multi-day summary the week strip reads.
const home = await api(aToken, "day");
const today = home.body.day.date;
check(home.headers.get("cache-control") === "no-store", "today's day read is never cached");
const sameDay = await api(aToken, `day?date=${today}`);
check(sameDay.status === 200 && sameDay.body.day.date === today && sameDay.body.day.consumed_kcal === 505,
  "asking for today by date returns the same day and total the app opens on", { date: sameDay.body.day.date });
const yesterday = dayCount(today, -1);
const past = await api(aToken, `day?date=${yesterday}`);
check(past.status === 200 && past.body.day.date === yesterday && past.body.day.consumed_kcal === 0
  && past.body.day.entries.length === 0 && past.body.day.remaining_kcal === past.body.day.goal_kcal,
  "a past day inside the free window reads that day, empty, not today's food", { date: past.body.day.date });

const tooOld = await api(aToken, `day?date=${dayCount(today, -40)}`);
check(tooOld.status === 403 && /outside your plan's range/.test(tooOld.body.error ?? ""),
  "a day 40 days back is refused by the free-plan window", { status: tooOld.status, error: tooOld.body.error });
check(!/[$£]|price|upgrade|subscribe/i.test(tooOld.body.error ?? ""),
  "the plan-range refusal mentions no price and no upgrade link");
for (const bad of ["not-a-date", "2026-02-31", "01-02-2026", "2026-2-1", dayCount(today, 1)]) {
  const refused = await api(aToken, `day?date=${encodeURIComponent(bad)}`);
  check(refused.status === 400 && /Check the date format \(YYYY-MM-DD\)/.test(refused.body.error ?? ""),
    `a date the app cannot read is refused: ${bad}`, { status: refused.status });
}
const week = await api(aToken, "days?days=7");
const rows = week.body.days ?? [];
check(week.status === 200 && week.headers.get("cache-control") === "no-store",
  "the week summary is served and never cached", week.status);
check(week.body.timezone === "Europe/London" && week.body.goal_kcal === 2000,
  "the week summary states the timezone and the goal once", { timezone: week.body.timezone, goal: week.body.goal_kcal });
check(rows.length === 7 && rows[0].date === dayCount(today, -6) && rows[6].date === today,
  "the week is seven rows, oldest first, ending today", rows.map((row) => row.date));
check(rows.slice(0, 6).every((row) => row.consumed_kcal === 0 && row.entry_count === 0 && row.remaining_kcal === 2000),
  "days with nothing logged are present and empty, so the strip has no holes");
check(rows[6].consumed_kcal === 505 && rows[6].remaining_kcal === 1495 && rows[6].entry_count === 2,
  "today's row carries the same total, calories left and entry count as the day read", rows[6]);

const clamped = await api(aToken, "days?days=99");
check(clamped.status === 200 && clamped.body.days?.length === 30
  && clamped.body.days[0].date === dayCount(today, -29) && clamped.body.days[29].date === today,
  "a longer request is clamped to the free plan's 30 days, not refused", { rows: clamped.body.days?.length });
const clampedTotal = clamped.body.days?.reduce((sum, row) => sum + row.consumed_kcal, 0);
check(clampedTotal === 505, "the clamped range still holds exactly today's food, nothing older", { total: clampedTotal });
for (const bad of ["0", "abc", "-3", "7.5"]) {
  check((await api(aToken, `days?days=${bad}`)).status === 400, `a day count the app cannot read is refused: ${bad}`);
}
check((await api(aToken, "days", "POST", {})).status === 405, "the week summary is read only");

const otherHome = await api(bToken, "day");
const otherToday = otherHome.body.day.date;
const otherDay = await api(bToken, `day?date=${otherToday}`);
check(otherDay.status === 200 && otherDay.body.day.consumed_kcal === 0 && otherDay.body.day.entries.length === 0,
  "a second account reading today by date sees none of the first account's entries");
const otherWeek = await api(bToken, "days?days=7");
check(otherWeek.status === 200 && otherWeek.body.days?.length === 7
  && otherWeek.body.days.every((row) => row.consumed_kcal === 0 && row.entry_count === 0
    && row.remaining_kcal === otherWeek.body.goal_kcal),
  "a second account's week is seven empty days, never the first account's rows", otherWeek.body.days?.map((row) => row.consumed_kcal));

// CAMC-4 Google sign-in bridge routes for the native Android app.
const authConfigRes = await fetch(BASE + "/api/app/auth/config");
const authConfig = await authConfigRes.json();
check(authConfigRes.status === 200
  && authConfigRes.headers.get("cache-control") === "no-store"
  && typeof authConfig.googleEnabled === "boolean",
  "auth config reports googleEnabled boolean with no-store", { status: authConfigRes.status, body: authConfig });

const googleStartRes = await fetch(BASE + "/api/app/auth/google", { redirect: "manual" });
if (!authConfig.googleEnabled) {
  check(googleStartRes.status === 503 && googleStartRes.headers.get("cache-control") === "no-store",
    "Google sign-in start returns 503 cleanly when Google secrets are absent", googleStartRes.status);
} else {
  const loc = googleStartRes.headers.get("location") ?? "";
  check(googleStartRes.status === 302 && loc.startsWith("https://accounts.google.com/")
    && (googleStartRes.headers.getSetCookie?.() ?? []).length > 0,
    "Google sign-in start redirects to Google with Better Auth state cookie", googleStartRes.status);
}

const completeAnon = await fetch(BASE + "/api/app/auth/google/complete", { redirect: "manual" });
check(completeAnon.status === 401 && completeAnon.headers.get("cache-control") === "no-store",
  "Google sign-in complete rejects anonymous requests with 401", completeAnon.status);

const cookieSignIn = await fetch(BASE + "/sign-in/email", {
  method: "POST",
  headers: { "content-type": "application/json", origin: BASE },
  body: JSON.stringify({ email: a.email, password: a.password }),
});
const sessionCookies = (cookieSignIn.headers.getSetCookie?.() ?? [])
  .map((c) => c.split(";")[0])
  .filter(Boolean)
  .join("; ");
const completeAuthed = await fetch(BASE + "/api/app/auth/google/complete", {
  redirect: "manual",
  headers: { cookie: sessionCookies },
});
const completeLoc = completeAuthed.headers.get("location") ?? "";
const callbackPrefix = "calorietracker://auth/callback#token=";
const bridgeToken = completeLoc.startsWith(callbackPrefix)
  ? decodeURIComponent(completeLoc.slice(callbackPrefix.length))
  : "";
if (bridgeToken) secrets.add(bridgeToken);
check(completeAuthed.status === 302
  && completeAuthed.headers.get("cache-control") === "no-store"
  && completeLoc.startsWith(callbackPrefix)
  && bridgeToken.length > 0,
  "Google sign-in complete redirects to calorietracker://auth/callback#token=<token>", completeAuthed.status);

const bridgedDay = await api(bridgeToken, "day");
check(bridgedDay.status === 200
  && bridgedDay.body.day.consumed_kcal === 505
  && bridgedDay.body.day.entries.length === 2,
  "bearer token from Google complete callback reads user A's day", { status: bridgedDay.status, consumed: bridgedDay.body.day?.consumed_kcal });

await tool("set_goal", { kcal: 2100, timezone: "Pacific/Kiritimati" });
result = await api(aToken, "day");
check(result.body.day.timezone === "Pacific/Kiritimati" && result.body.day.goal_kcal === 2100
  && result.body.day.date === new Intl.DateTimeFormat("en-CA", { timeZone: "Pacific/Kiritimati", year: "numeric", month: "2-digit", day: "2-digit" }).format(new Date()),
  "app today follows the profile timezone, not the device or UTC");

mkdirSync("proof", { recursive: true });
writeFileSync(PROOF, redact(lines.join("\n")) + "\n");
check(failures === 0, "Android app API proof complete", { failures });
process.exit(failures ? 1 : 0);
