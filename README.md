# Health (Android)

Personal food + health tracker. Kotlin/Compose, single-module, AGP 8.x / JDK 17.

## What it does

Four tabs (bottom nav):

- **Today** — today's foods eaten + macros. Target/consumed/remaining
  calories, a macros row (protein/fat/carbs/fiber/sugar; protein, fat, and
  carbs also show progress against their target when one is set), and per-day
  food + medicine lists. Tap an entry (or long-press → Edit) to override
  amount, unit, and macros for **that log row only** — the write goes to
  `daily-log` and never the food library. Swipe day with the prev/next
  buttons; tap the trash to delete an entry, or long-press → Select to
  bulk-delete from the toolbar. The gear edits the daily targets (calories
  plus optional protein/fat/carbs grams; a blank macro clears its target).
- **Log** — pick a food from the library, enter an amount (servings), and log
  it. Per-serving nutrition is scaled by the amount and written to
  `daily-log` with a UTC `timestamp` (the daily total sums nutrition
  directly, so the stored value must be the entry total, not per-serving).
- **Library** — browse and search the food catalog (`food-catalog`).
  Read-only: the catalog's source of truth is the org files in the notes
  (`resources/food/`), synced one-way into CouchDB. Tapping a food logs it
  (amount prompt), exactly like the Log tab.
- **Metrics** — health metric readings (`metrics-db`): the latest value
  per type (weight, blood pressure, waist, temperature, …), a per-type
  history with a line chart, and add/edit/delete for readings. Values are
  atomic numbers in one fixed unit per type (pounds, inches, °F; blood
  pressure is systolic/diastolic mmHg).

## Data sources

| Source | Used for |
|---|---|
| CouchDB `couch.example.com` (`daily-log`, `food-catalog`, `metrics-db`, `app-settings`) | daily log, food catalog, metric readings, daily targets |

Credentials are baked into `BuildConfig` in `app/build.gradle.kts` (same
CouchDB password as `movie_player`/`notes`).

## Day slicing

The daily log is sliced in an **America/Chicago** local day, converted to
UTC boundaries and compared against the `timestamp` field lexicographically
with `$gte`/`$lt`. See `FoodLogRepository`.

## Build

**Builds run on the designated build machine**. The release tooling builds and ships the APK; on a machine with the nix shell the local build works:

```sh
cd health
nix-shell shell.nix --run './gradlew :app:assembleDebug --no-daemon'
```

Release: `the release tooling`.

## Key source

- `data/Couch.kt` — CouchDB REST client (find / allDocs / get / insert / put / delete).
- `data/FoodLogRepository.kt` — daily log reads/writes + day-slice logic.
- `data/LibraryRepository.kt` — food catalog reads (read-only).
- `data/MetricsRepository.kt` — health metric readings.
- `data/SettingsRepository.kt` — daily targets (`app-settings` doc `targets`).
- `ui/today`, `ui/logfood`, `ui/library`, `ui/metrics` — the four screens.
