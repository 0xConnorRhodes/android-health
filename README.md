# Health (Android)

Personal food + nutrition tracker. Kotlin/Compose, single-module, AGP 8.x / JDK 17.

## What it does

Four tabs (bottom nav):

- **Today** — today's foods eaten + macros. Mirrors the (now-removed) `food_log`
  web tool: target/consumed/remaining calories, a macros row (protein/fat/carbs/
  fiber/sugar), and per-day food + medicine lists. Tap an entry (or long-press →
  Edit) to override amount, unit, and macros for **that log row only** — the
  write goes to `lists-food_log` and never the food library. Swipe day with the
  prev/next buttons; tap the trash to delete an entry, or long-press → Select
  to bulk-delete from the toolbar. Data comes from the daily consumption log
  in CouchDB (`lists-food_log`).
- **Log** — pick a food from the library, enter an amount (servings), and log it.
  Per-serving nutrition is scaled by the amount and written to `lists-food_log`
  with a UTC `timestamp` (the daily total sums nutrition directly, so the stored
  value must be the entry total, not per-serving).
- **Chat** — talk to the `food-log` agent (e.g. "I ate a banana and two eggs",
  "add a new food", "what did I eat today"). Uses the messaging backend
  (`agents.example.com`); generation is server-owned and polled, exactly
  like the standalone `messenger` app. A UnifiedPush ping (ntfy
  distributor) wakes the APK so the reply can notify on the lock screen.
- **Library** — browse and edit the food catalog (`lists-food_library`): name,
  type, serving, aliases, per-serving macros, source, etc. Add new entries (FAB)
  or delete existing ones. The agent reads/writes this same database.

## Data sources

| Source | Used for |
|---|---|
| CouchDB `couch.example.com` (`lists-food_log`, `lists-food_library`) | daily log + food catalog, HTTP Basic auth |
| messaging backend `agents.example.com` | chat with the `food-log` agent, `X-API-Key` |

Credentials are baked into `BuildConfig` in `app/build.gradle.kts` (same
CouchDB password as `movie_player`/`notes`, same API key as `messenger`).

## Day slicing

The daily log is sliced in a fixed **UTC-5** local day (matching the original
web tool), converted to UTC boundaries and compared against the `timestamp`
field lexicographically with `$gte`/`$lt`. See `FoodLogRepository`.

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
- `data/LibraryRepository.kt` — food catalog reads/edits (slug ids, rev upserts).
- `data/AgentClient.kt` — messaging REST client for the `food-log` agent.
- `notifications/ChatNotifier.kt` — MessagingStyle + inline reply.
- `push/HealthPushService.kt` — UnifiedPush wake on food-log settle.
- `ui/today`, `ui/logfood`, `ui/chat`, `ui/library` — the four screens.
