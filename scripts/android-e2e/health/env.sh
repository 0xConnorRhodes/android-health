#!/usr/bin/env bash
# Shared setup for health e2e scenarios: starts the local CouchDB double
# (backend.py, in-memory, never touches any real server), seeds it via
# /__seed, and configures the app's on-device connection settings to the
# double via the debug-only SettingsTestReceiver.
#
# Every route demands the credentials the double was seeded with,
# and the app is configured with the same values on device (HC_CONFIG),
# so a passing scenario proves the app sends the credentials the user
# entered in Settings. Scenarios run sequentially; the port is fixed and
# the base URL is set to http://10.0.2.2:$HC_PORT (the emulator's host
# loopback alias).
#
# Helpers: HC_SEED '<json>'  (dbs seed; credentials are added here)
#          HC_STATE          (dumps every database's docs)
#          HC_CONFIG         (writes the app's connection settings on device)
#          HC_LAUNCH         (configure + cold launch, waits for Today)
#          HC_DOCS <suffix>  (one database's docs as json, "[]" when absent)
set -euo pipefail

# The shared e2e harness (adb_e, e2e_launch, dump and assertion helpers)
# is vendored one level up; the double is this app's own.
. "$(dirname "${BASH_SOURCE[0]}")/../lib.sh"

HC_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
HC_PORT=8793
HC_BASE="http://127.0.0.1:${HC_PORT}"
HC_LOG="$E2E_OUT/backend.log"
# Synthetic credentials: nothing real is used anywhere in the harness. The
# app is configured with these exact values on device (HC_CONFIG) and the
# double refuses requests that do not carry them.
HC_USER="e2e-user"
HC_PASS="e2e-pass-7c31d9a4b6f2"
HC_PREFIX="health-"
HC_BASE_URL="http://10.0.2.2:${HC_PORT}"

hc_start_backend() {
    if curl -s --max-time 1 "$HC_BASE/__health" | grep -q true; then
        # A previous scenario's backend can outlive it: a scenario that
        # re-registers the EXIT trap (e.g. 05's purge_probes) silently
        # replaces hc_kill_backend. Reap by command line and start fresh —
        # sequential local runs only, nothing else binds this port.
        echo "e2e: stale backend on $HC_PORT, reaping it" >&2
        pkill -f "backend.py --port $HC_PORT" 2>/dev/null || true
        sleep 1
    fi
    python3 "$HC_DIR/backend.py" --port "$HC_PORT" >"$HC_LOG" 2>&1 &
    HC_BACKEND_PID=$!
    for _ in $(seq 1 20); do
        curl -s --max-time 1 "$HC_BASE/__health" 2>/dev/null | grep -q true && return 0
        sleep 0.5
    done
    echo "e2e: backend did not come up; log:" >&2
    cat "$HC_LOG" >&2
    return 1
}

hc_kill_backend() {
    [ -n "${HC_BACKEND_PID:-}" ] && kill "$HC_BACKEND_PID" 2>/dev/null || true
    wait "${HC_BACKEND_PID:-}" 2>/dev/null || true
    HC_BACKEND_PID=""
}
trap hc_kill_backend EXIT

HC_SEED() { # <json: {"dbs": {"food-log": [...], ...}}>
    local payload
    payload=$(python3 - "$HC_USER" "$HC_PASS" "$HC_PREFIX" "$1" <<'PY'
import json, sys
seed = json.loads(sys.argv[4])
seed["user"] = sys.argv[1]
seed["password"] = sys.argv[2]
seed["prefix"] = sys.argv[3]
print(json.dumps(seed))
PY
)
    local code
    code=$(curl -s -o /dev/null -w '%{http_code}' -X POST \
        "$HC_BASE/__seed" -H 'Content-Type: application/json' -d "$payload")
    [ "$code" = "200" ] || { echo "e2e: seed failed ($code)" >&2; return 1; }
}

HC_STATE() {
    curl -s "$HC_BASE/__state"
}

HC_DOCS() { # <suffix> -> that database's docs as json
    HC_STATE | python3 -c "
import json, sys
state = json.load(sys.stdin)
db = state.get('$HC_PREFIX' + sys.argv[1]) or {}
print(json.dumps(db.get('docs', [])))
" "$1"
}

HC_PUT() { # <suffix> '<docs json array>' — add/update docs mid-scenario
    local code
    code=$(curl -s -o /dev/null -w '%{http_code}' -X POST \
        "$HC_BASE/__docs" -H 'Content-Type: application/json' \
        -d "$(python3 - "$HC_PREFIX$1" "$2" <<'PY'
import json, sys
print(json.dumps({"db": sys.argv[1], "docs": json.loads(sys.argv[2])}))
PY
)")
    [ "$code" = "200" ] || { echo "e2e: doc write failed ($code)" >&2; return 1; }
}

HC_CONFIG() { # write the app's connection settings on device (the same
              # values the double enforces), via the debug receiver
    # Explicit component: the action-filter broadcast is not delivered
    # to a stopped package here even with --include-stopped-packages,
    # and HC_LAUNCH force-stops the app before this broadcast.
    adb_e shell am broadcast \
        -n com.connor.health/.data.SettingsTestReceiver \
        -a com.connor.health.SETTINGS_TEST \
        --es base_url "$HC_BASE_URL" \
        --es db_prefix "$HC_PREFIX" \
        --es user "$HC_USER" \
        --es password "$HC_PASS" >/dev/null
}

HC_LAUNCH() { # configure + cold launch, waits for the Today screen
    # No force-stop before the broadcast: a force-stopped app receives NO
    # broadcasts at all (even explicit-component ones) until it is started
    # again, and the configure never lands (verified on the pooled fold
    # AVD). The receiver runs in whatever process state the app is in.
    HC_CONFIG
    # The receiver's prefs.edit{} is apply() (async flush, and the first
    # write also runs a Keystore keygen); killing the process early loses
    # the write and the launch cold-reads empty prefs — Not configured
    # forever. Wait until the file on device actually carries the prefix,
    # then stop the process and launch (verified on the pooled fold AVD).
    for _ in $(seq 1 30); do
        prefs=$(adb_e shell "run-as $PKG cat shared_prefs/settings.xml 2>/dev/null" || true)
        case "$prefs" in *db_prefix*) break ;; esac
        sleep 0.5
    done
    adb_e shell am force-stop "$PKG" 2>/dev/null || true
    sleep 1
    e2e_launch "$PKG/.MainActivity"
    e2e_wait_text "FOOD" 30
}
