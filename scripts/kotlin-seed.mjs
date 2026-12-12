// Seeds the account the native Kotlin app's UI test signs in with, on the Worker that
// scripts/kotlin-emulator-proof.sh starts on a GitHub-hosted runner. It goes through the real
// sign-up, OAuth and MCP path with a Claude-style client, so today's meal carries the "Claude"
// source exactly as a real chat would write it, and adds one meal yesterday for the day strip.
//
//   BASE=http://127.0.0.1:8788 node scripts/kotlin-seed.mjs /tmp/kotlin-seed.env
//
// Writes shell-quoted KEY='value' lines to the file named on the command line, for the proof
// script to source. The password goes only to that file, never to stdout.
import { writeFileSync } from "node:fs";

import { makeConnector } from "./lib/oauth.mjs";

const BASE = process.env.BASE ?? "http://127.0.0.1:8788";
const out = process.argv[2];
if (!out) throw new Error("usage: node scripts/kotlin-seed.mjs <env-file>");

const secrets = new Set();
const redact = (s) => [...secrets].reduce((t, v) => t.split(v).join("<redacted>"), s);
const log = (...a) => console.log(redact(a.map((x) => (typeof x === "string" ? x : JSON.stringify(x))).join(" ")));
let failures = 0;
const check = (ok, label, detail) => {
  if (!ok) failures++;
  log(`${ok ? "PASS" : "FAIL"}: ${label}${detail === undefined ? "" : " -> " + JSON.stringify(detail)}`);
};

const TODAY_MEAL = { name: "Porridge with banana", kcal: 310, portion_text: "1 bowl" };
const YESTERDAY_MEAL = { name: "Pasta bake", kcal: 650, portion_text: "1 plate" };

const connect = makeConnector({ base: BASE, check, log, secrets, userAgent: "Claude" });
const user = await connect("kotlin");

const add = async (meal, id) => {
  const response = await user.rpc("tools/call", { name: "add_entry", arguments: meal }, id);
  const text = response.body?.result?.content?.[0]?.text;
  check(response.status === 200 && typeof text === "string", `MCP add_entry "${meal.name}"`, response.status);
  return JSON.parse(text).entry;
};

const today = await add(TODAY_MEAL, 1);
const yesterday = await add({ ...YESTERDAY_MEAL, eaten_at: new Date(Date.now() - 86_400_000).toISOString() }, 2);
check(today.client_name === "Claude" && today.source === "mcp", "today's meal is stamped as Claude over MCP", {
  source: today.source,
  client_name: today.client_name,
});
check(yesterday.local_date < today.local_date, "yesterday's meal sits on the day before today", {
  today: today.local_date,
  yesterday: yesterday.local_date,
});

const quote = (value) => `'${String(value).replace(/'/g, "'\\''")}'`;
const env = {
  TEST_EMAIL: user.email,
  TEST_PASSWORD: user.password,
  TODAY: today.local_date,
  YESTERDAY: yesterday.local_date,
  TODAY_KCAL: TODAY_MEAL.kcal,
  YESTERDAY_KCAL: YESTERDAY_MEAL.kcal,
  TODAY_MEAL: TODAY_MEAL.name,
  YESTERDAY_MEAL: YESTERDAY_MEAL.name,
};
writeFileSync(out, Object.entries(env).map(([k, v]) => `${k}=${quote(v)}`).join("\n") + "\n", { mode: 0o600 });
log(`Seeded ${user.email}: ${TODAY_MEAL.name} ${TODAY_MEAL.kcal} kcal on ${today.local_date}, ` +
  `${YESTERDAY_MEAL.name} ${YESTERDAY_MEAL.kcal} kcal on ${yesterday.local_date}.`);
process.exit(failures ? 1 : 0);
