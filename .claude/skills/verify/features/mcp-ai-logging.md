# MCP AI logging

A user connects an AI chat (Claude, ChatGPT or the Inspector CLI) to the Worker's `/mcp`
endpoint, signs in once, and then logs food, reads the day, edits and deletes entries and sets the
goal by talking. Every tool is scoped to the signed-in user, and each entry keeps the source and
the client name that wrote it, so the app can show `Added from Claude`.

## Sub-features

- `tools-list` advertises the six tools: get_day, list_entries, add_entry, update_entry, delete_entry, set_goal.
- `add-through-ai` writes an entry with source `mcp` and the client's name.
- `read-day` returns the same totals the app shows, in the user's timezone.
- `edit-and-delete` changes or removes an entry and returns the new day total.
- `set-goal-timezone` sets the daily goal and can pin the day to an IANA timezone.
- `consent-page` shows `Allow access?` before an AI client is connected.

## How to get to it (user POV)

- Add the Worker's `/mcp` URL as a custom connector in Claude or ChatGPT, then complete the
  consent screen at `/consent`.
- In the chat, say what you ate or ask what you have eaten today.
- Open `/sign-in` to see the sign-in page and `/health` for the tool list.

## Driving it with verifier/drive.mjs

Preconditions: `API_URL` from `verifier/start-app.sh`, and `curl -s "$API_URL/health"` returns `{"ok":true}` with the six tool names.

- **List the tools.** Run `node verifier/drive.mjs mcp-tools "$API_URL" pstack-verifier@example.com pstack-verifier-local-only`. The answer lists `get_day`, `list_entries`, `add_entry`, `update_entry`, `delete_entry` and `set_goal`.
- **Add from the AI.** Run `node verifier/drive.mjs mcp-call "$API_URL" pstack-verifier@example.com pstack-verifier-local-only add_entry '{"name":"Greek yoghurt","kcal":120}'`. The result carries the new entry with `source` `mcp` and `clientName` `Claude`, plus the new day total.
- **Read the day.** Run `node verifier/drive.mjs mcp-call "$API_URL" pstack-verifier@example.com pstack-verifier-local-only get_day '{}'`. The total includes the entry just added, and the date is today in the profile timezone.
- **Change it.** Run `node verifier/drive.mjs mcp-call "$API_URL" pstack-verifier@example.com pstack-verifier-local-only update_entry '{"id":4,"kcal":150}'`, then `delete_entry` with the same id. The day total moves by the difference and then drops by the whole entry.
- **Set the goal and timezone.** Run `node verifier/drive.mjs mcp-call "$API_URL" pstack-verifier@example.com pstack-verifier-local-only set_goal '{"kcal":2100,"timezone":"Pacific/Kiritimati"}'`, then read the app's home. It shows `of 2,100 kcal goal` and a day label in that timezone, not UTC.
- **Check the surfaces.** Run `node verifier/drive.mjs open "$API_URL/sign-in"` and `node verifier/drive.mjs open "$API_URL/consent"`. The first shows `Sign in to Calorie Tracker`, the second shows `Allow access?` with Allow and Deny.
- **Scripted end to end.** `scripts/e2e-v1.mjs` does the whole OAuth 2.1 flow with PKCE for two users and every tool, and writes the transcript to `proof/e-v1-e2e.txt`.

## Gotchas

- `verifier/drive.mjs mcp-call` opens its own connection per call. A token from an earlier call is
  not reused, so each call signs in again; that is slow but never stale.
- The MCP transport is stateless. Do not expect the advertised tool list or a session id to
  survive between calls.
- `add_entry` without `eaten_at` stamps now, and the local_date comes from the profile timezone at
  write time. Changing the timezone later moves which day new entries count against, not old ones.
- Tool errors say `outside your plan's range` and never mention a price. Text promising an upgrade
  is a product bug, not a test failure to accept.
- A connector test against the live claude.ai or ChatGPT needs a real account and a public URL.
  That is a manual note, not something this harness can drive.
