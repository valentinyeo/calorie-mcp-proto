# Calorie Tracker on Android: Kotlin and Compose architecture

Ticket: https://app.hypertask.ai/detail/project-15553/112459 (CAMC-1)
Status: proposed shape, written before Slice 2 and Slice 3 start.
Owner decision this waits on: none. Slice 2 builds the two API routes below, Slice 3 builds the app.

## Goal

The Android app reads and writes the same food log as the web app and the MCP endpoint, through
the same Worker API. It opens on today: calories eaten, the goal, calories left, macros and the
day's meals. It is native Kotlin with Jetpack Compose, the same toolchain as Multiprompt Android,
and the day strip plus the ledger below are the whole first screen.

The riskiest part of an Android app is not the screen. It is the day you look at, the number you
show for it, and whether two surfaces can disagree about the same row. This document fixes the
shapes that decide those things before any code exists.

## Where the app sits today

- One Cloudflare Worker (`src/index.ts`) owns the MCP endpoint, the app REST API and the pages.
- The log lives in D1. `src/db.ts` is the only place that reads or writes `entries` and `profile`,
  and every statement is scoped by `user_id`.
- The Android app today is the web bundle in a Capacitor shell (`.github/workflows/android.yml`),
  so its routes are the app routes in `src/app-api.ts`.
- The app API returns one day, today only: `GET /api/app/day`, plus add, edit, delete and restore
  on `/api/app/entries`. Nothing returns a week, and nothing accepts a date.

Slice 2 adds the two read routes the day strip and the ledger need. Slice 3 is the Kotlin app
itself. Neither needs a schema change: `entries.local_date` and `profile.timezone` already hold
what a week view needs.

## Shape 1 (recommended): a Kotlin and Compose app in `android-app/`, one repo, MVI

One Gradle project in this repo, beside the Worker, building one app. Screens are Compose, state
is a sealed UI state, and the only thing that can change the log is a typed call to the Worker.

```
android-app/
  settings.gradle.kts, build.gradle.kts, gradle/libs.versions.toml
  app/src/main/kotlin/ai/hypertask/calorie/
    domain/            Kcal, EntryId, LocalDateIso, SessionToken, DaySummary, Entry, DayStatus
    data/              DayApi (Ktor), DayRepository, SessionStore, DayDao + Room, WorkerDtos
    ui/day/            DayScreen, DayStrip, DayHeroCard, MealLedger, DayIntent, DayReducer, DayUiState
    ui/theme/          Color, Type, Motion, Shape
    di/                AppContainer (manual, no reflection)
  app/src/test/        pure domain and reducer tests
  app/src/androidTest/ Compose UI tests against a fake DayApi
```

### Domain primitives

Types carry the rules the Worker already enforces, so an illegal value cannot reach the wire.

```kotlin
@JvmInline value class Kcal private constructor(val value: Int) {
  companion object {
    val RANGE = 0..20_000
    fun of(raw: Int): Kcal = require(raw in RANGE) { "kcal outside $RANGE: $raw" }.let(::Kcal)
  }
}

@JvmInline value class EntryId(val value: Long) {
  init { require(value > 0) { "entry id must be positive" } }
}

@JvmInline value class LocalDateIso private constructor(val value: String) {
  // YYYY-MM-DD, the same string src/db.ts localDate() produces. Ordered, no timezone attached.
  companion object {
    private val SHAPE = Regex("""\d{4}-\d{2}-\d{2}""")
    fun of(raw: String): LocalDateIso = require(SHAPE.matches(raw)) { "not a local date: $raw" }.let(::LocalDateIso)
  }
}

@JvmInline value class SessionToken(val value: String) {
  override fun toString(): String = "SessionToken(***)" // never logged, never in a crash report
}
```

`LocalDateIso` is a date, not an instant. The app never computes a local date from a clock: the
Worker stamps `local_date` at write time in the profile timezone, exactly as `src/db.ts` does, and
the app displays what it is given. A phone whose timezone differs from the profile therefore
cannot shift a meal to another day.

### Boundary DTOs and the client

Wire types are separate from domain types, parsed once, strictly.

```kotlin
@Serializable
data class DayDto(
  val date: String,
  val goal_kcal: Int,
  val consumed_kcal: Int,
  val remaining_kcal: Int,
  val protein_g: Double = 0.0,
  val carbs_g: Double = 0.0,
  val fat_g: Double = 0.0,
  val timezone: String,
  val entries: List<EntryDto>,
)

@Serializable
data class DayDtoEnvelope(val day: DayDto)

@Serializable
data class EntryDto(
  val id: Long,
  val eaten_at: String,
  val local_date: String,
  val name: String,
  val kcal: Int,
  val portion_text: String? = null,
  val source: String,
  val client_name: String? = null,
)

val WorkerJson = Json {
  ignoreUnknownKeys = false   // a field the app does not know is a version skew, not a shrug
  explicitNulls = false
  encodeDefaults = true
}
```

- Ktor client, `OkHttp` engine, `ContentNegotiation` with `WorkerJson`, `HttpTimeout` at 15 s,
  `expectSuccess = false` so a 4xx becomes a typed `ApiError` rather than an exception the UI has
  to guess at.
- One `Authorization: Bearer <SessionToken>` header from `SessionStore`, attached by a client
  plugin. No screen ever builds a request itself.
- `DayRepository` is the only place that maps DTO to domain and decides what to cache. It returns
  `Result<DaySummary>`, never throws into a composable.

### UI state and the reducer

```kotlin
sealed interface DayUiState {
  data object SignedOut : DayUiState
  data object Loading : DayUiState
  data class Ready(
    val selected: LocalDateIso,
    val hero: DayHero,
    val strip: List<StripDay>,
    val meals: List<MealRow>,
    val pendingUndo: PendingUndo? = null,
    val refreshing: Boolean = false,
  ) : DayUiState
  data class Failed(val reason: LoadFailure) : DayUiState
}

sealed interface DayHero {                      // one of, never a pair of booleans
  data class Remaining(val left: Kcal) : DayHero
  data class Over(val overshoot: Kcal) : DayHero
}

sealed interface DayIntent {
  data class SelectDay(val date: LocalDateIso) : DayIntent
  data object Refresh : DayIntent
  data class AddEntry(val name: String, val kcal: Kcal, val portion: String?) : DayIntent
  data class EditEntry(val id: EntryId, val kcal: Kcal) : DayIntent
  data class DeleteEntry(val id: EntryId) : DayIntent
  data class UndoDelete(val id: EntryId) : DayIntent
  data object ClearUndo : DayIntent
}

fun reduce(state: DayUiState, event: DayEvent): DayUiState  // pure, no coroutines, no Android types
```

Zero loose boolean pairs: no `isOver: Boolean` next to `remaining: Int`, no `loading` next to
`error`. `Remaining` and `Over` cannot both be true, and the compiler says so.

### Persistence and dependency injection

- Session: `DataStore` Preferences holds the session token, sealed with Tink AEAD
  (`com.google.crypto.tink:tink-android`) using a key in the Android Keystore. `androidx.security:security-crypto`
  is deprecated and is not used.
- Day cache: Room holds the last seven days so the screen paints before the network answers, keyed
  by `local_date` with the Worker's own `date` string. The cache is written only from a Worker
  response; it is never a source of truth for a day the Worker has not sent.
- Opt-in outbox is out of scope for Slice 3. Writes are online-only and say so when offline; a
  silent queue that replays writes later is what produces the duplicate and resurrection bugs the
  formal model is there to prevent.
- DI: one manual `AppContainer` built in `Application.onCreate()`. No Hilt, no KSP, no reflection,
  and a build that fails on an unused dependency instead of a runtime crash at 2 a.m. Hilt stays a
  later refactor if the graph outgrows one file; nothing in this shape depends on it.

## Shape 2 (alternative): Compose UI over a Rust core through UniFFI

Same Compose screens, but the domain, the cache and the sync logic live in a Rust crate compiled
into the APK, called through UniFFI-generated bindings.

- What it buys: one implementation of offline sync shared later with iOS and a CLI, strong
  invariants at the FFI boundary, and the Rust and Rat Stack rigour Valentin defaults new projects
  to.
- What it costs now: a second toolchain in CI for every build (cargo-ndk, NDK version pinned,
  UniFFI bindings regenerated on every signature change), a longer feedback loop on the screen
  work that is most of Slice 3, and a cross-language test seam that has to be driven on a device to
  prove anything.
- The Laziness Protocol decides it: there is exactly one client today, the offline sync logic does
  not exist yet, and sharing with iOS is out of scope in `docs/spec.md`. Build the Rust core when
  a second client needs the same logic, not before. Keep the seam honest by keeping the domain in
  plain Kotlin types that a Rust core could later replace file by file.

**Decision: Shape 1.** Shape 2 is the migration path, not the first version.

## Compile-time rigor fence

Rust and Rat Stack get their strength from rules the compiler enforces. Android can have most of
that, and this app does, from the first commit.

- `allWarningsAsErrors = true` for every Kotlin compilation in the app module. A warning is a
  failing build, not a comment in review.
- Explicit API mode (`explicitApi()`) for `domain/` and `data/`, so a public type states its type
  and its visibility.
- No platform types in the domain: `domain/` is a plain JVM module with no Android dependency, so
  `java.time` and Kotlin stdlib only, and its tests run on the JVM in seconds.
- `ktlint` on `check`, with the Kotlin official style and imports ordered.
- `detekt` with a project config that fails the build on `LongMethod`, `ComplexCondition`,
  `ReturnCount` above 2 in reducers, `ForbiddenComment`, `MagicNumber` in `ui/`, and unused or
  forbidden imports (`kotlinx.coroutines.runBlocking` in UI code, `println`).
- Sealed state machines for anything with three or more outcomes: day load, day hero, the add
  sheet, the undo bar. `when` over a sealed type has no `else`, so a new case is a compile error.
- Pure reducer tests: every `DayIntent` against every reachable `DayUiState`, no coroutines and no
  Android test runner.
- Compose UI tests for the three journeys that matter: switch day on the strip, add a meal, delete
  and undo inside 30 seconds. They run on `macos-latest` with a real emulator, not Robolectric.
- One rule that only a test can hold: `SessionToken.toString()` is redacted, asserted directly.

## Variant A: Day Strip and Ledger

The first screen is one day, a week of context, and the meals that make the number. Anchors:
Apple Health's summary card for the hero, Linear for the list density and typography, and Emil
Kowalski's design engineering rules for every transition. Nothing on this screen is invented: a
week strip, a summary card, a list, and a swipe are all patterns people already know.

### 7-day strip

- Seven pills, Monday to Sunday of the week that contains the selected day, built from
  `GET /api/app/days?days=7`.
- Each pill: weekday initial (M T W T F S S), the day number, and one status dot.
  - Dot filled accent: eaten under the goal that day.
  - Dot outline with the accent: at or within 5 percent over the goal.
  - Dot warning colour: more than 5 percent over.
  - Dot hollow grey: no entries that day.
  - Dot absent for a future day, and the pill is not tappable.
- One tap selects a day and reloads the ledger for it. The selected pill is filled and the others
  are not; no ring, no underline, no second highlight.
- Swiping the ledger horizontally moves one day at a time, in the same direction as the strip.
- Today's pill carries the label `Today` in the accessibility description, never a second colour.

### Daily hero card

- Apple Health's summary card shape: one big number, a caption, a bar, three small macro rows.
- `Calories eaten today` as the caption, then the eaten number and `kcal` in a smaller unit style.
- The goal line reads `of 2,000 kcal goal` on the left and `600 left` or `120 over` on the right,
  from the `Remaining` or `Over` sealed state. Never `-120`.
- A single progress bar, accent under the goal, warning over it, and no gradient.
- Protein, Carbs and Fat as three small rows with a label, a value in grams and a thin bar each.
  Values come from the Worker already rounded, so the app never rounds.
- Every number on this card uses `fontFeatureSettings = "tnum"` (tabular figures), so the number
  does not jitter as it changes and the digits line up with the ledger's kcal column.

### Meal ledger

- Newest first, one row per entry, in the order the Worker returns them.
- Each row: `HH:mm` time on the left in tabular figures, the food name on the first text line, and
  on the second line the portion and a source badge.
- Source badge maps `source` and `client_name` to one of: `Claude`, `ChatGPT · Photo`, `CLI`,
  `Manual`. Unknown combinations show `Manual` rather than the raw column value.
- Calories right-aligned, tabular figures, one decimal-free integer, unit in a smaller style.
- Row height is constant whether or not a portion exists, and a long food name truncates at one
  line with an ellipsis. Nothing reflows when a row is deleted.
- Empty day: one line, `Nothing logged yet. Tap + to add food.` No illustration, no arrow.

## Motion, in Compose

Every duration and curve below is a token in `ui/theme/Motion.kt`. No composable writes its own
duration or easing.

```kotlin
object Motion {
  val Enter = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)   // decisive out, no bounce
  val Exit  = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)   // sheet drawer and larger surfaces
  const val Fast = 150                                  // day switch, colour and alpha
  const val Base = 200                                  // card and sheet entrance
  const val Slow = 240                                  // the ledger's cross-fade on day switch
  const val PressScale = 0.97f                          // press feedback, 160 ms in, 120 ms out
  const val EntranceScale = 0.95f                       // entrance, never 0f
}
```

- Day switch: the strip selection animates over `Fast` with `Enter`; the hero numbers cross-fade
  over `Slow`. The strip does not slide; the ledger does not jump.
- Press feedback: `graphicsLayer { scaleX = s; scaleY = s }` driven by `animateFloatAsState` at
  `PressScale`, 160 ms with `Enter`. Exact felt scale, applied only to the row or pill pressed.
- Add and edit sheet: `ModalBottomSheet` with `Exit` on open and close, drag-down dismissal with a
  velocity threshold, and a scrim that fades rather than flashing. A sheet that cannot be dragged
  down by the finger that opened it is a bug.
- Delete: `SwipeToDismissBox` with velocity-based confirmation (threshold on velocity, not only
  distance), then a 30 second Undo snackbar wired to `POST /api/app/entries/<id>/restore`. The row
  collapses over `Fast`; the list closes the gap, it does not jump.
- Entrances: `scale(EntranceScale)` plus alpha on first composition, over `Base`. Never
  `scale(0f)`; nothing on this screen appears from a point.
- Reduced motion: read `Settings.Global.ANIMATOR_DURATION_SCALE`. At `0`, every duration becomes
  0 ms, press scale is skipped, the sheet still opens and closes, and the swipe still works. The
  preference is read once per activity and exposed through a `CompositionLocal`, not read inside
  every composable.
- No animated number counting on load. The number that is true the moment the data arrives is the
  number that shows.

## Worker API additions for Slice 2

Both routes live in `src/app-api.ts` beside the existing day read, use the same session check,
call the same helpers in `src/db.ts`, and reuse `assertInRange` semantics from `src/tools.ts`. No
new table, no new migration.

### `GET /api/app/day?date=YYYY-MM-DD`

- `date` is optional and defaults to today in the profile timezone (`localDate(new Date(), profile.timezone)`).
- A free account may read today and the 29 days before it. Anything earlier answers `403` with
  `{"error":"That date is outside your plan's range (free plan: 2026-01-04 onwards)."}`. A paid
  account (`pro_until` in the future) may read any past date up to its period end.
- A malformed date answers `400` with the same message the app shows for a bad body. A future date
  answers `400`: there is nothing logged there yet.
- Body is the existing `{ day }` object, so the app reuses one parser:

```json
{
  "day": {
    "date": "2026-02-01",
    "goal_kcal": 2000,
    "consumed_kcal": 835,
    "remaining_kcal": 1165,
    "protein_g": 41.5,
    "carbs_g": 92,
    "fat_g": 28,
    "timezone": "Europe/London",
    "entries": [
      { "id": 3, "eaten_at": "2026-02-01T12:41:00.000Z", "local_date": "2026-02-01",
        "name": "Chicken salad", "kcal": 420, "portion_text": "1 bowl",
        "source": "mcp", "client_name": "Claude" }
    ]
  }
}
```

### `GET /api/app/days?days=7`

- `days` defaults to `7`, is clamped to `1..30` for a free account, and to `1..90` for a paid one.
- Returns the goal and timezone once, then one row per day, oldest first, including days with no
  entries so the strip does not have holes.
- Costs one `listBetween` over the range plus one profile read, not one query per day.

```json
{
  "timezone": "Europe/London",
  "goal_kcal": 2000,
  "days": [
    { "date": "2026-01-26", "consumed_kcal": 1980, "remaining_kcal": 20, "entry_count": 4 },
    { "date": "2026-01-27", "consumed_kcal": 0, "remaining_kcal": 2000, "entry_count": 0 }
  ]
}
```

- `remaining_kcal` can be negative when the day went over, and the app renders `Over`; the route
  does not clamp it, because clamping would hide the overshoot the hero is there to show.
- The window is computed from `localDate(new Date(), profile.timezone)` and the same 30-day guard
  as `assertInRange`, so a request for 30 days on a free plan is answered exactly, and 31 is
  clamped rather than refused.
- Both routes join the app's existing `cache-control: no-store` reply, and both are checked by the
  formal model's invariants once Slice 2 lands (`formal/food-log-invariants.mjs` already models the
  range and the day total).

## CI and the emulator, for Slice 2 and Slice 3

Everything runs on GitHub-hosted runners, never on the shared VPS. Two jobs, one file
(`.github/workflows/android-app.yml`), both capped so the whole workflow stays under 20 minutes.

1. **Linux fast job** (`ubuntu-24.04`, `timeout-minutes: 10`): `./gradlew ktlintCheck detekt
   testDebugUnitTest assembleDebug`, with `actions/setup-java` (Temurin 21) and the Gradle cache.
   This is the gate every pull request waits on, and it needs no emulator. The debug APK is
   uploaded as an artifact.
2. **macOS emulator job** (`macos-latest`, `timeout-minutes: 15`): Apple Silicon, so the emulator
   runs on the Hypervisor framework (HVF) with an arm64 system image, which boots in about a
   minute instead of the software-rendered minutes an x86 image needs. It starts a local Worker on
   the runner (`wrangler dev`, migrations, seed), installs the debug APK, drives sign-in, a day
   switch, an add, a delete and an undo with `adb` and the Compose UI tests, then captures screens
   proof with `adb exec-out screencap -p` and uploads it. The APK under test is built with the API
   base pointed at the runner's local Worker, so nothing talks to production.

The emulator job is allowed to be `continue-on-error: false` only once it has passed ten times in a
row. Until then it runs and reports, and the Linux job plus the existing pstack verifier are the
merge gates. A flaky red check that everyone learns to ignore is worse than no check.

## What Slice 2 and Slice 3 each build

Slice 2 (Worker, testable today):

1. `GET /api/app/day?date=` and `GET /api/app/days?days=` in `src/app-api.ts`, with the shared
   range and day-total helpers.
2. App-route coverage for both in `scripts/e2e-app.mjs`: today, a date inside the window, a date
   outside it, a week with an empty day, and a second account (isolation).
3. A GitHub-hosted emulator job that already boots an emulator and installs the Capacitor APK, so
   the hardware path is proven before the Kotlin app exists.

Slice 3 (the app):

1. `android-app/` skeleton with the rigor fence on: `-Werror`, explicit API, ktlint, detekt.
2. `domain/` and its JVM tests, then `data/` against a fake `DayApi`, then the reducer tests.
3. `DayScreen` in the order hero, strip, ledger, then the sheet, then swipe and undo.
4. The Compose UI tests and the macOS emulator proof, screenshot on the ticket.

Definition of done for Slice 3: the Linux job green, the emulator job green, a screenshot of the
real screen in the ticket comment, and the pstack verifier PASS on the pull request head. The
pstack verifier drives the web bundle today, so the Android proof has to come from the emulator
job's screenshot and UI test log, not from the verifier.

## What Slice 3 shipped

Slice 3 (CAMC-3) built Shape 1 with these differences from the plan above, each one smaller:

- The domain is its own Gradle module, `:domain`, a plain JVM module, so "no Android imports" is
  enforced by the build rather than by review. `explicitApi()` is on for `:domain`.
- The strip shows the rolling seven days the Worker returns, oldest first and ending today, not
  Monday to Sunday. Picking a calendar week would mean computing a date on the phone.
- CI is `.github/workflows/android-kotlin.yml` on `ubuntu-24.04` with KVM, the recipe
  `.github/workflows/android-device.yml` already proved, not a macOS runner. Its emulator job runs
  `scripts/kotlin-emulator-proof.sh` and fails the build when the UI test fails.
- The Room day cache is not built yet: the app reads online only and says so when it cannot reach
  the Worker. Writes were already online-only in this design.

## Risks this shape does not remove

- The web app and the Kotlin app will disagree the first time one of them computes a day locally.
  The rule above (`local_date` comes from the Worker, always) is the mitigation, and it has to be
  enforced in review.
- Compose's `ModalBottomSheet` drag behaviour differs between versions. Pin Compose BOM, and treat
  a sheet that cannot be dismissed by a fast drag as a release blocker.
- The macOS emulator job is the most expensive thing here. If it drifts past 15 minutes, move the
  UI tests to a nightly and keep the screenshot proof on the release build only.
- Detekt's defaults are noisy. The config that ships is the config with each suppression written
  down and justified in the same commit, not a silenced config.
