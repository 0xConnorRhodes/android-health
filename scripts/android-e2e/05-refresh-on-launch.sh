#!/usr/bin/env bash
# health refresh-on-launch: launching the app — cold start AND warm relaunch
# (process still alive, brought back from the home screen) — must show fresh
# CouchDB data on the food log (Today) and Metrics tabs with no manual
# refresh. The warm leg is the bug this scenario guards: before the fix the
# Today screen only refetched on tab re-entry or a local write, so entries
# logged externally while the app was backgrounded (e.g. an external client logging food
# while away from the app) stayed invisible until the toolbar Refresh was tapped.
#
# Data: writes clearly-named probe docs into the PRODUCTION daily-log
# (and metrics-db) while the app is backgrounded, asserts they appear
# without any refresh tap, then deletes them (trap + start-of-run purge of
# same-named leftovers). Probes live for seconds and are named "E2E … Probe".
#
# Needs, on the host running the scenario:
#   HEALTH_E2E_COUCH_PASS_FILE   file with the CouchDB admin password
#                                (default /tmp/health-e2e-couch-pass)
#
# Postures: the refresh legs run unfolded; on a fold AVD the scenario then
# folds and re-asserts Today rendering + status-bar legibility in both
# postures (skipped on non-foldable AVDs).
. "$(dirname "${BASH_SOURCE[0]}")/../lib.sh"

PKG="${E2E_PKG:?}"
COUCH_LOG="https://couch.example.com/daily-log"
COUCH_MET="https://couch.example.com/metrics-db"
COUCH_PASS_FILE="${HEALTH_E2E_COUCH_PASS_FILE:-/tmp/health-e2e-couch-pass}"
[ -f "$COUCH_PASS_FILE" ] || { echo "missing couch pass file $COUCH_PASS_FILE"; exit 1; }
AUTH="user:$(cat "$COUCH_PASS_FILE")"

RUN_ID=$(date +%s)
COLD_ID="e2e-refresh-cold-$RUN_ID"
WARM_ID="e2e-refresh-warm-$RUN_ID"
COLD_NAME="E2E Cold Probe $RUN_ID"
WARM_NAME="E2E Warm Probe $RUN_ID"
MET_TYPE="e2e_refresh_probe"   # MetricsScreen labels it "E2e refresh probe"

urlescape() { python3 -c 'import urllib.parse,sys; print(urllib.parse.quote(sys.argv[1], safe=""))' "$1"; }

couch_doc() { # DB_URL ID — doc JSON on stdout ("" when absent)
    curl -s -u "$AUTH" "$1/$(urlescape "$2")"
}

couch_del() { # DB_URL ID — best effort
    local rev
    rev=$(couch_doc "$1" "$2" | python3 -c 'import json,sys; print(json.load(sys.stdin).get("_rev",""))' 2>/dev/null)
    [ -n "$rev" ] && curl -s -o /dev/null -u "$AUTH" \
        -X DELETE "$1/$(urlescape "$2")?rev=$rev"
    return 0
}

purge_probes() {
    # A curl-like User-Agent is required: the reverse proxy in front of
    # couch.example.com 403s the default Python-urllib UA as a bot.
    python3 - "$AUTH" <<'PY' | while IFS='|' read -r db id; do
import json, sys, urllib.request, base64
auth = base64.b64encode(sys.argv[1].encode()).decode()
UA = {"Content-Type": "application/json", "User-Agent": "health-e2e/1.0",
      "Authorization": "Basic " + auth}
sel = {"$or": [
    {"$and": [{"name": {"$gte": "E2E Cold Probe"}}, {"name": {"$lt": "E2E Cold ProbF"}}]},
    {"$and": [{"name": {"$gte": "E2E Warm Probe"}}, {"name": {"$lt": "E2E Warm ProbF"}}]},
    {"type": "e2e_refresh_probe"},
]}
for db in ("daily-log", "metrics-db"):
    req = urllib.request.Request(
        f"https://couch.example.com/{db}/_find", method="POST",
        data=json.dumps({"selector": sel, "limit": 100}).encode(), headers=dict(UA))
    body = json.load(urllib.request.urlopen(req))
    for doc in body.get("docs", []):
        print(f"{db}|{doc['_id']}")
PY
        couch_del "https://couch.example.com/$db" "$id"
    done
}
trap purge_probes EXIT

insert_log_probe() { # ID NAME
    local ts code
    ts=$(date -u +%Y-%m-%dT%H:%M:%S.000Z)
    code=$(curl -s -o /dev/null -w '%{http_code}' -u "$AUTH" -X PUT "$COUCH_LOG/$1" \
        -H 'Content-Type: application/json' \
        -d "$(printf '{"name":"%s","type":"food","amount":1,"unit":"","timestamp":"%s","nutrition":{"calories":0}}' "$2" "$ts")")
    [ "$code" = "201" ] || { echo "e2e: insert log probe $1 failed ($code)" >&2; exit 1; }
}

# --- clean slate ------------------------------------------------------------
purge_probes
adb_e shell am force-stop "$PKG"
adb_e shell wm size reset >/dev/null 2>&1 || true
adb_e shell wm density reset >/dev/null 2>&1 || true

# --- leg 1: cold start fetches fresh ---------------------------------------
insert_log_probe "$COLD_ID" "$COLD_NAME"
e2e_launch "$PKG/.MainActivity"
e2e_wait_text "FOOD" 30
e2e_scroll_to_text "$COLD_NAME" 24   # node helpers are exact-match, not substring
e2e_screenshot 01-cold-probe
e2e_assert_status_bar_legible "$E2E_OUT/01-cold-probe.png" cold-probe

# --- leg 2: warm relaunch (process alive) fetches fresh — the fixed bug ----
PID1=$(adb_e shell pidof "$PKG" | tr -d '[:space:]')
[ -n "$PID1" ] || { echo "e2e: app not running after cold start" >&2; exit 1; }
adb_e shell input keyevent KEYCODE_HOME
sleep 2
insert_log_probe "$WARM_ID" "$WARM_NAME"
curl -s -o /dev/null -u "$AUTH" -X PUT "$COUCH_MET/e2e-refresh-met-$RUN_ID" \
    -H 'Content-Type: application/json' \
    -d '{"type":"e2e_refresh_probe","timestamp":"'$(date -u +%Y-%m-%dT%H:%M:%S.000Z)'","amount":42,"unit":"pounds"}'
# Relaunch via the launcher intent: warm start, the existing task/activity
# resumes. No tap on the Today screen's Refresh button ever happens.
e2e_launch "$PKG"
sleep 2
PID2=$(adb_e shell pidof "$PKG" | tr -d '[:space:]')
if [ -z "$PID2" ] || [ "$PID1" != "$PID2" ]; then
    echo "e2e: process restarted ($PID1 -> $PID2); leg is not a warm relaunch" >&2
    exit 1
fi
# The list keeps its scroll position across the relaunch (leg 1 scrolled to
# the bottom), so bring the FOOD header back before asserting the screen.
e2e_scroll_up_to_text "FOOD" 8
e2e_wait_text "FOOD" 15
# No manual refresh: the probe must appear on its own after the relaunch.
e2e_scroll_to_text "$WARM_NAME" 24
e2e_screenshot 02-warm-probe
e2e_assert_status_bar_legible "$E2E_OUT/02-warm-probe.png" warm-probe

# --- leg 3: other tabs refresh through the same launch signal --------------
e2e_tap_text "Metrics"
e2e_wait_text "Add reading" 15
e2e_scroll_to_text "E2e refresh probe" 24  # exact label from MetricReading.label()
e2e_screenshot 03-metrics-probe

# --- leg 4: fold posture rendering (fold AVDs only) ------------------------
STATE=$(adb_e shell cmd device_state print-state 2>/dev/null | tr -dc '0-9')
if [ -n "$STATE" ]; then
    e2e_tap_text "Today"
    e2e_scroll_up_to_text "FOOD" 8   # list may still be scrolled from leg 2
    e2e_wait_text "FOOD" 10
    adb_e emu fold; sleep 4
    e2e_scroll_up_to_text "FOOD" 8
    e2e_wait_text "FOOD" 10
    e2e_screenshot_matching_display 04-folded-today
    e2e_assert_status_bar_legible "$E2E_OUT/04-folded-today.png" folded-today
    adb_e emu unfold; sleep 5
    e2e_wait_text "FOOD" 10
    e2e_screenshot_matching_display 05-unfolded-today
    e2e_assert_status_bar_legible "$E2E_OUT/05-unfolded-today.png" unfolded-today
fi

# --- cleanup is verified ----------------------------------------------------
purge_probes
LEFT=$(python3 - "$AUTH" <<'PY'
import json, sys, urllib.request, base64
auth = base64.b64encode(sys.argv[1].encode()).decode()
UA = {"Content-Type": "application/json", "User-Agent": "health-e2e/1.0",
      "Authorization": "Basic " + auth}
sel = {"$or": [
    {"$and": [{"name": {"$gte": "E2E Cold Probe"}}, {"name": {"$lt": "E2E Cold ProbF"}}]},
    {"$and": [{"name": {"$gte": "E2E Warm Probe"}}, {"name": {"$lt": "E2E Warm ProbF"}}]},
    {"type": "e2e_refresh_probe"},
]}
n = 0
for db in ("daily-log", "metrics-db"):
    req = urllib.request.Request(
        f"https://couch.example.com/{db}/_find", method="POST",
        data=json.dumps({"selector": sel, "limit": 100}).encode(), headers=dict(UA))
    n += len(json.load(urllib.request.urlopen(req)).get("docs", []))
print(n)
PY
)
[ "$LEFT" = "0" ] || { echo "e2e: $LEFT probe doc(s) left in CouchDB" >&2; exit 1; }

echo "e2e: PASS — fresh data on launch (cold + warm relaunch, no manual refresh)"
