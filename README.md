# Health

An Android food and health tracker: daily log, macro targets,
read-only food catalog, metric history, over your own CouchDB.

## What it does

Four data tabs plus Settings (bottom nav):

- **Today** — today's foods eaten and medicines taken, with target,
  consumed and remaining calories, a macros row (protein, fat, carbs,
  fiber, sugar; the first three also show progress against an optional
  target), and per-day food and medicine lists. Tap an entry (or
  long-press, Edit) to override the amount, unit, or macros for that
  log row only; the write never touches the catalog. Swipe between
  days, tap the trash to delete, long-press, Select to bulk-delete.
  The gear edits the daily targets (calories plus optional
  protein/fat/carbs grams; a blank macro clears its target).
- **Log** — pick a food from the catalog, enter an amount in servings,
  and log it. Per-serving nutrition is scaled by the amount and stored
  as the entry's total (the daily sum reads nutrition directly).
- **Library** — browse and search the food catalog. Read-only: the
  catalog is seeded externally, one-way into CouchDB; the app never
  writes it. Tapping a food logs it, exactly like the Log tab.
- **Metrics** — health metric readings (weight, blood pressure, waist,
  hips, temperature and kin): the latest value per type, a per-type history
  with a line chart, and add/edit/delete. Values are atomic numbers in
  one fixed unit per type (pounds, inches, degrees Fahrenheit; blood
  pressure is systolic/diastolic mmHg).

## Data model

A CouchDB server holds four databases, named `<prefix>food-log`
(the daily log), `<prefix>food-library` (the catalog),
`<prefix>metrics` (readings), and `<prefix>app-settings` (the targets
doc) for the prefix you choose. Missing databases are created on
first use. Log docs carry an ISO-8601 UTC `timestamp`; the daily view
is sliced in an America/Chicago local day, converted to UTC
boundaries and compared lexicographically. The settings doc
(`targets`) holds the daily calorie/macro targets, so other clients
can read and write the same targets.

## Configuration

Nothing about a server is baked into the build. The connection (base
URL, database prefix, username, password) is entered once in
**Settings** and stored on the device; the password is
Keystore-encrypted at rest. The data tabs stay hidden until every
field is set, and the settings survive app updates.

Local diagnostics are opt-in (a Settings toggle): app events and
crash records append to a file in the app's own storage and nothing
leaves the device.

## Settings import over ADB

The same settings bundle the in-app import takes (Settings > Import
settings) can be applied over adb, so a script or agent can bootstrap a
fresh install without touching the screen. Two surfaces, both explicit
component only (no intent filters):

```sh
# silent path (needs the one-time grant; result bundle + logcat):
adb shell content call --uri content://com.connor.health.adbimport \
    --method import --arg "$(cat settings-blob.json)"

# or the approval screen (field names only, one Import tap):
adb shell am start -n com.connor.health/.AdbImportActivity \
    --es content "$(cat settings-blob.json)"

adb logcat -d -s AdbSettingsImport
```

(The blob is passed as one device-side command with the JSON in single
quotes; `--es path /path/on/device` also works when the file is
somewhere the app can read — its own dirs only, on modern Android.)

How it stays safe:

- Only the adb shell (or root) can reach the silent path: a provider
  call carries the sender's Binder uid, and the provider refuses every
  other caller outright, so no other app on the device can trigger an
  import, silently or with a tap.
- The silent path additionally needs the one-time grant: "Allow future
  ADB imports without asking" on the approval screen (or Allow/Revoke
  in the import section), flipped in person once. Without it the
  provider refuses with `reason=needs_grant`, and the screen always
  shows the field-names-only summary and the same one approval tap as
  the in-app import — an activity cannot verify who started it, so
  the tap is the gate there.
- Values never reach the screen or the log: summaries name fields,
  results name sections plus the raw probe outcome (OK (HTTP 200) or
  the same error the section's own Test connection button shows).
  A malformed file's error is shown raw on screen; the logcat line
  carries the reason only.
- After applying, the filled sections are probed exactly like the
  in-app import and the raw outcomes are shown; the content call
  returns `result=applied|rejected`, `reason=…`, `fields=…` (sorted),
  and `test.<section>=ok|fail`, and logcat carries `RESULT APPLIED
  fields=…`, `TEST <section> ok|fail`, and `RESULT REJECTED reason=…`
  under the `AdbSettingsImport` tag for scripts to read.

Threat model, plainly: ADB access on an unlocked, authorized device is
already game over for anything on it, so the gate is not against adb
itself — it is against every other app on the device (which can never
reach this surface) and against a rogue adb host applying settings
silently (which needs the one-time grant, granted on the screen, in
person). Rotate a token, revoke the grant, and a stale host is back to
needing the tap.

## Building

Needs JDK 17 and an Android SDK (platform 35, build-tools 35.0.0; the
Gradle wrapper pins Gradle 8.11.1). With Nix, `nix-shell` in this repo
provides both:

```
nix-shell --run './gradlew :app:assembleDebug'
```

APK out: `app/build/outputs/apk/debug/app-debug.apk`.

## End-to-end scenarios

`scripts/android-e2e/` carries the e2e harness: `lib.sh` is the shared
helper library, and the scenarios plus `env.sh` and `backend.py` live
under `scripts/android-e2e/health/`. `backend.py` is an in-memory
CouchDB double (the exact REST surface the app uses, auth enforced);
`env.sh` starts and
seeds the double and configures the app on device through a
debug-only broadcast receiver. The scenarios are fully local: the app
talks to the double over the emulator's host loopback, and no scenario
reaches any real server. Run one with the shared harness
(`android-e2e` tooling on the maintainer's machines), or by hand:

```
adb shell am broadcast -n com.connor.health/.data.SettingsTestReceiver \
  -a com.connor.health.SETTINGS_TEST --es base_url http://10.0.2.2:8793 \
  --es db_prefix health- --es user e2e-user --es password secret
```

## Releases

Releases are built on the maintainer's machines (the version is
assigned from the highest version already published, the APK is signed
with the same key as the deployed app, and both facts are verified
before upload) and published as GitHub Releases here, with the APK
attached.
