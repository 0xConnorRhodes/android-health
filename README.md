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
