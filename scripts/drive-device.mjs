// Drives the installed APK on an Android emulator over the WebView's Chrome DevTools
// protocol, records the screen and writes the device proof. Runs on a GitHub-hosted
// runner only, never on our server.
//
//   adb install -r android/app/build/outputs/apk/debug/app-debug.apk
//   adb shell am start -n dev.calorie.tracker/.MainActivity
//   node scripts/drive-device.mjs
//
// Talks to the WebView's own DevTools socket directly, using Node's built-in fetch and
// WebSocket. Playwright's connectOverCDP sends Browser.setDownloadBehavior, which a WebView
// target rejects with "Browser context management is not supported", so the raw protocol is
// the only way in.
import { execFileSync, spawn } from "node:child_process";
import { mkdirSync, writeFileSync } from "node:fs";
import { setTimeout as sleep } from "node:timers/promises";

import { makeConnector } from "./lib/oauth.mjs";

const BASE = process.env.BASE ?? "http://127.0.0.1:8788";
const PROOF = process.env.PROOF ?? "proof/app-device.txt";
const SHOT = process.env.SHOT ?? "proof/device-home.png";
const VIDEO = process.env.VIDEO ?? "proof/device-demo.mp4";
const DEVTOOLS = process.env.DEVTOOLS ?? "http://127.0.0.1:9222";

const lines = [`SOFT-1274 APK on Android. API ${BASE}. Run at ${new Date().toISOString()}.`];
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

const adb = (...args) => execFileSync("adb", args, { encoding: "utf8" });
const payload = (response) => JSON.parse(response.body.result.content[0].text);

const deviceVersion = adb("shell", "getprop", "ro.build.version.release").trim();
const model = adb("shell", "getprop", "ro.product.model").trim();
check(deviceVersion.length > 0, "an Android device is attached", { model, version: deviceVersion });

// The same Claude-style client the other proofs use, so the entry label is "Added from Claude".
const connect = makeConnector({ base: BASE, check, log, secrets, userAgent: "Claude" });
const user = await connect("device-a");
payload(await user.rpc("tools/call", {
  arguments: { kcal: 310, name: "Porridge with banana", portion_text: "1 bowl" },
  name: "add_entry",
}, 1));

// Record the screen for the whole run, then attach the video to the ticket.
const recording = `/data/local/tmp/device-demo-${Date.now()}.mp4`;
const recorder = spawn("adb", ["shell", "screenrecord", "--bit-rate", "4000000", "--time-limit", "120", recording], {
  stdio: "ignore",
});
recorder.unref();
log(`Screen recording started: ${recording}`);

let socket;
for (let attempt = 0; attempt < 20; attempt++) {
  socket = adb("shell", "cat", "/proc/net/unix")
    .split("\n")
    .map((line) => (line.trim().split(/\s+/).pop() ?? "").replace(/^@/, ""))
    .find((name) => name.startsWith("webview_devtools_remote_"));
  if (socket) break;
  await sleep(1000);
}
check(socket !== undefined, "the app's WebView is debuggable", socket);
adb("forward", "--remove-all");
adb("forward", "tcp:9222", `localabstract:${socket}`);
await sleep(1000);

// The WebView registers its DevTools target a moment after the socket appears, so poll the list.
const findTarget = async () => {
  try {
    const res = await fetch(`${DEVTOOLS}/json/list`, { cache: "no-store" });
    if (!res.ok) return null;
    const targets = await res.json();
    const pages = targets.filter((t) => t.type === "page" && typeof t.webSocketDebuggerUrl === "string");
    return pages.find((t) => (t.url ?? "").startsWith("https://localhost")) ?? pages[0] ?? null;
  } catch {
    return null;
  }
};

let target = null;
for (let attempt = 0; attempt < 40 && target === null; attempt++) {
  target = await findTarget();
  if (target === null) await sleep(500);
}
check(target !== null, "the WebView DevTools target is listed", target === null ? null : target.url);

// A plain CDP client: one call at a time keyed by id, no browser-level commands a WebView rejects.
const openCdp = (url) => new Promise((resolve, reject) => {
  const ws = new WebSocket(url);
  const pending = new Map();
  let nextId = 0;

  ws.addEventListener("message", (event) => {
    let message;
    try {
      message = JSON.parse(typeof event.data === "string" ? event.data : Buffer.from(event.data).toString("utf8"));
    } catch {
      return;
    }
    const waiting = pending.get(message.id);
    if (waiting === undefined) return;
    pending.delete(message.id);
    if (message.error) waiting.reject(new Error(`${message.error.message} (${message.error.code})`));
    else waiting.resolve(message.result);
  });
  ws.addEventListener("close", () => {
    for (const waiting of pending.values()) waiting.reject(new Error("the CDP socket closed"));
    pending.clear();
  });
  ws.addEventListener("error", () => reject(new Error(`cannot open the CDP socket at ${url}`)));
  ws.addEventListener("open", () => resolve({
    send(method, params = {}) {
      const id = nextId++;
      return new Promise((res, rej) => {
        pending.set(id, { resolve: res, reject: rej });
        ws.send(JSON.stringify({ id, method, params }));
      });
    },
    close() {
      ws.close();
    },
  }));
});

const client = await openCdp(target.webSocketDebuggerUrl);

const evalJs = async (expression) => {
  const result = await client.send("Runtime.evaluate", { expression, awaitPromise: true, returnByValue: true });
  if (result.exceptionDetails !== undefined) {
    const detail = result.exceptionDetails.exception?.description ?? result.exceptionDetails.text ?? "unknown error";
    throw new Error(`the page threw: ${detail}`);
  }
  return result.result?.value;
};

const waitFor = async (fnExpr, timeoutMs = 30000) => {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    try {
      if (await evalJs(fnExpr)) return true;
    } catch {
      // The page is still loading and has no default execution context yet.
    }
    await sleep(250);
  }
  return false;
};

const jsText = (sel) => `(() => {
  const el = document.querySelector(${JSON.stringify(sel)});
  return el === null ? null : el.textContent.trim();
})()`;

// Foldkit listens to input, submit and click events only, so a native value set plus bubbling
// input/change events is what actually moves its model.
const jsFill = (sel, value) => `(() => {
  const el = document.querySelector(${JSON.stringify(sel)});
  if (el === null) return false;
  const setValue = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value").set;
  setValue.call(el, ${JSON.stringify(value)});
  el.dispatchEvent(new Event("input", { bubbles: true }));
  el.dispatchEvent(new Event("change", { bubbles: true }));
  return true;
})()`;

const jsClick = (label, exact = true) => `(() => {
  const wanted = ${JSON.stringify(label)};
  const buttons = [...document.querySelectorAll("button")];
  const text = (el) => (el.textContent ?? "").trim();
  const match = buttons.find((el) => (el.getAttribute("aria-label") ?? "").trim() === wanted)
    ?? buttons.find((el) => ${exact ? "text(el) === wanted" : "text(el).includes(wanted)"});
  if (match === undefined) return false;
  match.click();
  return true;
})()`;

const jsHasEntry = `[...document.querySelectorAll(".rows button")].some((el) => (el.textContent ?? "").includes("Toast, wholemeal"))`;

const total = async () => (await evalJs(jsText(".total-number"))) ?? "";

try {
  check(await waitFor(jsClick("Sign in")), "the APK installs, opens and shows the sign-in screen");

  check(await evalJs(jsFill('input[placeholder="you@example.com"]', user.email)), "the email field takes the test account");
  check(await evalJs(jsFill('input[placeholder="Your password"]', user.password)), "the password field takes the test password");
  await evalJs(jsClick("Sign in"));

  if (!(await waitFor(`document.querySelector(".total-number") !== null`))) {
    throw new Error("the home screen did not appear after sign-in");
  }
  check(await total() === "310", "home shows today's calories from the server on the device", await total());
  check(await evalJs(`document.body.innerText.includes("Added from Claude")`), "the Claude entry shows with its source");
  check(await evalJs(jsText(".goal-row .left")) === "1,690 left", "home shows calories left");

  mkdirSync("proof", { recursive: true });
  writeFileSync(SHOT, execFileSync("adb", ["exec-out", "screencap", "-p"]));

  check(await evalJs(jsClick("Add food")), "the add-food button opens the sheet");
  check(await waitFor(`document.querySelector(".sheet") !== null`, 10000), "the add-food sheet renders");
  check(await evalJs(jsFill('input[placeholder="Porridge with banana"]', "Toast, wholemeal")), "the food field takes a name");
  check(await evalJs(jsFill('input[placeholder="310"]', "90")), "the calories field takes a number");
  check(await evalJs(jsClick("Add to log")), "the sheet submits");
  check(await waitFor(`document.querySelector(".sheet") === null`, 20000), "the sheet closes after adding");
  check(await waitFor(jsHasEntry, 20000), "the new entry appears in the list");
  check(await total() === "400", "adding food on the device updates today's total", await total());

  check(await evalJs(jsClick("Toast, wholemeal", false)), "the new entry opens for editing");
  check(await waitFor(`document.querySelector(".sheet") !== null`, 10000), "the edit sheet renders");
  check(await evalJs(jsClick("Delete entry")), "the delete button removes the entry");
  check(await waitFor(`!${jsHasEntry}`, 20000), "the deleted entry leaves the list");
  check(await total() === "310", "deleting on the device updates today's total", await total());

  check(await waitFor(`document.querySelector(".undo-button") !== null`, 10000), "the undo button is available");
  check(await evalJs(jsClick("Undo")), "undo triggers restore");
  check(await waitFor(jsHasEntry, 20000), "undo brings the entry back");
  check(await total() === "400", "undo puts the entry back on the device", await total());
} catch (error) {
  check(false, "the device run reached the end", error instanceof Error ? error.message : String(error));
  try {
    log(`Page text at failure:\n${await evalJs("document.body.innerText")}`);
  } catch (inner) {
    log(`Could not read the page text: ${inner instanceof Error ? inner.message : String(inner)}`);
  }
  try {
    writeFileSync(SHOT.replace(/\.png$/, "-failure.png"), execFileSync("adb", ["exec-out", "screencap", "-p"]));
  } catch {}
} finally {
  try { client.close(); } catch {}
}

// Stop the recording and pull it out of the emulator (best effort on software-rendered CI emulators).
try {
  try { adb("shell", "pkill", "-INT", "screenrecord"); } catch {}
  await sleep(2000);
  execFileSync("adb", ["pull", recording, VIDEO], { stdio: "inherit" });
  log(`Screen recording saved: ${VIDEO}`);
} catch (error) {
  log(`Note: screen recording unavailable on this emulator (${error instanceof Error ? error.message : String(error)})`);
}
try { adb("shell", "rm", "-f", recording); } catch {}

mkdirSync("proof", { recursive: true });
writeFileSync(PROOF, redact(lines.join("\n")) + "\n");
check(failures === 0, "APK device proof complete", { failures });
process.exit(failures ? 1 : 0);
