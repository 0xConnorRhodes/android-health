#!/usr/bin/env bash
# health refresh-on-launch: launching the app, cold start AND warm relaunch
# (process still alive, brought back from the home screen), must show fresh
# data on the food log (Today) and Metrics tabs with no manual refresh. The
# warm leg is the bug this scenario guards: before the fix the Today screen
# only refetched on tab re-entry or a local write, so entries logged
# externally while the app was backgrounded stayed invisible until the
# toolbar Refresh was tapped.
#
# Data: probe docs are written into the local double's daily-log (and
# metrics) database while the app is backgrounded, asserted to appear
# without any refresh tap, then deleted (trap + start-of-run purge of
# same-named leftovers). Probes live for seconds and are named "E2E ... Probe".
#
# Postures: the refresh legs run unfolded; on a fold AVD the scenario then
# folds and re-asserts Today rendering + status-bar legibility in both
# postures (skipped on non-foldable AVDs).
. "$(dirname "${BASH_SOURCE[0]}")/env.sh"

PKG="${E2E_PKG:?}"

hc_start_backend

RUN_ID=$(date +%s)
COLD_ID="seed-cold-$RUN_ID"
WARM_ID="seed-warm-$RUN_ID"
COLD_NAME="E2E Cold Probe $RUN_ID"
WARM_NAME="E2E Warm Probe $RUN_ID"
MET_TYPE="e2e_refresh_probe"   # MetricsScreen labels it "E2e refresh probe"

hc_del_doc() { # SUFFIX ID — best-effort delete through the double
    # The doc routes are auth-enforced (the whole point of the double); the
    # control endpoints are not, so these curls must carry the credentials.
    curl -s -u "$HC_USER:$HC_PASS" "$HC_BASE/$(python3 -c "import urllib.parse,sys; print(urllib.parse.quote('$HC_PREFIX'+sys.argv[1], safe=''))" "$1")/$(urlescape "$2")" \
        | python3 -c 'import json,sys; print(json.load(sys.stdin).get("_rev",""))' \
        | while read -r rev; do
            [ -n "$rev" ] && curl -s -o /dev/null -u "$HC_USER:$HC_PASS" -X DELETE \
                "$HC_BASE/$HC_PREFIX$1/$(urlescape "$2")?rev=$rev"
          done
    return 0
}

urlescape() { python3 -c 'import urllib.parse,sys; print(urllib.parse.quote(sys.argv[1], safe=""))' "$1"; }

seed_log_probe() { # ID NAME -> docs json
    local ts
    ts=$(date -u +%Y-%m-%dT%H:%M:%S.000Z)
    python3 - "$1" "$2" "$ts" <<'PY'
import json, sys
print(json.dumps([
    {"_id": sys.argv[1], "name": sys.argv[2], "type": "food", "amount": 1,
     "unit": "", "timestamp": sys.argv[3], "nutrition": {"calories": 0}},
]))
PY
}

hc_insert_log_probe() { # ID NAME
    HC_PUT food-log "$(seed_log_probe "$1" "$2")"
}

purge_probes() {
    HC_DOCS food-log | python3 -c '
import json, sys
for d in json.load(sys.stdin):
    if d.get("name", "").startswith("E2E ") and "Probe" in d.get("name", ""):
        print(d["_id"])
' | while read -r id; do hc_del_doc food-log "$id"; done
    HC_DOCS metrics | python3 -c '
import json, sys
for d in json.load(sys.stdin):
    if d.get("type") == "e2e_refresh_probe":
        print(d["_id"])
' | while read -r id; do hc_del_doc metrics "$id"; done
}
# purge_probes replaces env.sh's hc_kill_backend EXIT trap (a second trap
# registration wins), so run both — the backend must die with the scenario.
trap 'purge_probes; hc_kill_backend' EXIT

# --- clean slate ------------------------------------------------------------
purge_probes
adb_e shell am force-stop "$PKG"
adb_e shell wm size reset >/dev/null 2>&1 || true
adb_e shell wm density reset >/dev/null 2>&1 || true

# Base seed: one library food + one today entry so the app has content.
HC_SEED "{\"dbs\": {
  \"food-library\": [
    {\"_id\": \"seed-banana-$RUN_ID\", \"name\": \"Banana\", \"type\": \"food\",
     \"serving\": \"1 medium\", \"description\": \"\", \"aliases\": [],
     \"nutrition\": {\"calories\": 232}, \"nutritionSource\": \"\",
     \"restaurant\": \"\", \"ingredients\": [], \"maxDosage\": \"\", \"tags\": [], \"notes\": \"\"}
  ],
  \"food-log\": [
    {\"_id\": \"seed-log-$RUN_ID\", \"name\": \"Banana\", \"type\": \"food\",
     \"amount\": 1, \"unit\": \"servings\", \"nutrition\": {\"calories\": 232},
     \"timestamp\": \"$(date -u +%Y-%m-%dT%H):00:00.000Z\"}
  ]
}}"

# --- leg 1: cold start fetches fresh ---------------------------------------
hc_insert_log_probe "$COLD_ID" "$COLD_NAME"
HC_LAUNCH
e2e_scroll_to_text "$COLD_NAME" 24   # node helpers are exact-match, not substring
e2e_screenshot 01-cold-probe
e2e_assert_status_bar_legible "$E2E_OUT/01-cold-probe.png" cold-probe

# --- leg 2: warm relaunch (process alive) fetches fresh — the fixed bug ----
PID1=$(adb_e shell pidof "$PKG" | tr -d '[:space:]')
[ -n "$PID1" ] || { echo "e2e: app not running after cold start" >&2; exit 1; }
adb_e shell input keyevent KEYCODE_HOME
sleep 2
hc_insert_log_probe "$WARM_ID" "$WARM_NAME"
HC_PUT metrics "[{\"type\":\"e2e_refresh_probe\",\"timestamp\":\"$(date -u +%Y-%m-%dT%H:%M:%S.000Z)\",\"amount\":42,\"unit\":\"pounds\"}]"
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
sleep 1
LEFT=$(HC_DOCS food-log | python3 -c '
import json, sys
print(sum(1 for d in json.load(sys.stdin)
          if d.get("name", "").startswith("E2E ") and "Probe" in d.get("name", "")))
') || LEFT=1
LEFT_MET=$(HC_DOCS metrics | python3 -c '
import json, sys
print(sum(1 for d in json.load(sys.stdin) if d.get("type") == "e2e_refresh_probe"))
') || LEFT_MET=1
[ "$LEFT" = "0" ] || { echo "e2e: $LEFT probe doc(s) left in the double's daily-log" >&2; exit 1; }
[ "$LEFT_MET" = "0" ] || { echo "e2e: $LEFT_MET probe doc(s) left in the double's metrics" >&2; exit 1; }

echo "e2e: PASS, fresh data on launch (cold + warm relaunch, no manual refresh)"
