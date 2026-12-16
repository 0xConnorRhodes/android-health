# health (Android, Kotlin)

A food and metrics tracker: a daily food/medicine log with
macro targets, a read-only food catalog, metric readings with per-type
history, over a CouchDB backend. `applicationId com.connor.health`
(the install identity, it must never change, or installs stop being
updates).

## Layout

```
app/src/main/java/com/connor/health/
  data/                # Couch client, repositories (daily log, catalog,
                       # metrics, targets), SettingsStore (on-device
                       # connection, KeystoreCipher-encrypted password),
                       # local-only Telemetry
  ui/                  # Compose screens: today (day view + targets
                       # dialog), logfood, library, metrics, settings,
                       # theme
  HealthApp.kt         # Application: settings store, repositories,
                       # foreground signal, crash capture
app/src/debug/         # SettingsTestReceiver: the e2e hook that writes
                       # the connection settings from a broadcast (debug
                       # variant only, never in a release APK)
scripts/android-e2e/   # e2e harness: lib.sh is the shared helper
                       # library; the scenarios, backend.py (an in-memory
                       # CouchDB double) and env.sh (starts/seeds it and
                       # configures the app on device) live under health/
scripts/bin/run-checks # the push gate: a thin pointer to the central
                       # check suite
```

## Invariants worth keeping

- `applicationId com.connor.health` and the signing key are the
  install identity: changing either turns every update into a fresh
  install and wipes on-device data.
- The build bakes no server values. The CouchDB connection (URL,
  prefix, user, password) is user-entered in Settings and
  Keystore-encrypted at rest; anything that needs a server must follow
  that pattern, not add a BuildConfig field. `HealthApp` implements
  `HealthDeps` and hands the repositories a per-call Couch client, so
  a Settings change applies without a process restart.
- The daily-log day slice is an America/Chicago local day converted to
  UTC boundaries and compared lexicographically against the stored
  `timestamp` (see FoodLogRepository.getDay; the boundary formatter
  must stay `.withZone(ZoneOffset.UTC)` or evening entries silently
  land on the next day).
- Log docs store the TOTAL nutrition for the entry (per-serving
  nutrition scaled by the amount at log time); the day totals sum
  nutrition directly.
- The catalog is read-only in the app: LibraryRepository never writes.
  A manual override on a logged entry writes the log doc only.
- Telemetry (data/Telemetry.kt) has no network client: events and
  crash records go to files/telemetry/events.jsonl on the device only,
  behind the off-by-default Settings toggle.
- The e2e fixtures are fully local (backend.py on 127.0.0.1, the
  emulator reaches it as 10.0.2.2); a scenario that reaches any real
  server is a bug.
- Learnings about this app live in the estate home repo
  (apps/android/learnings/), never here; learnings/** is gitignored
  and the gate audits it.

## Working on it

Builds run with JDK 17 (AGP 8.7.3, compileSdk 35):
`nix-shell --run './gradlew :app:assembleDebug'`. The e2e scenarios
run through the shared harness on the build machine; see README.md for
the manual broadcast that configures the app against the local double.
