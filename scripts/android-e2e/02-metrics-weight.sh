#!/usr/bin/env bash
# health metrics landing — the Metrics tab lists the latest reading per type
# against the real metrics-db database (read-only: no taps into history,
# no FAB). The expected weight VALUE is read from CouchDB at runtime (the
# database grows over time; it once held exactly one reading, and
# the pinned assertion broke when new readings landed).
. "$(dirname "${BASH_SOURCE[0]}")/../lib.sh"

PKG="${E2E_PKG:?}"
COUCH_PASS_FILE="${HEALTH_E2E_COUCH_PASS_FILE:-/tmp/health-e2e-couch-pass}"
[ -f "$COUCH_PASS_FILE" ] || { echo "missing couch pass file $COUCH_PASS_FILE"; exit 1; }
AUTH="user:$(cat "$COUCH_PASS_FILE")"

# Latest weight reading → the card's value label ("the formatted value"; formatMetricNum
# drops a trailing .0, one decimal otherwise). No mango sort: it needs a
# dedicated index; fetch and sort client-side instead.
EXPECT=$(curl -s -A "health-e2e/1.0" -u "$AUTH" -X POST \
    "https://couch.example.com/metrics-db/_find" \
    -H 'Content-Type: application/json' \
    -d '{"selector":{"type":"weight"},"limit":200,"fields":["timestamp","amount"]}' \
    | python3 -c '
import json, sys
docs = sorted(json.load(sys.stdin)["docs"], key=lambda d: d["timestamp"], reverse=True)
amount = docs[0]["amount"]
print(int(amount) if amount == int(amount) else ("%.1f" % amount).rstrip("0").rstrip("."))') \
    || { echo "e2e: could not read latest weight from CouchDB" >&2; exit 1; }

e2e_launch "$PKG/.MainActivity"
e2e_wait_text "FOOD" 30

# "Metrics" appears only in the bottom nav from the Today screen.
e2e_tap_text "Metrics"
e2e_wait_text "Weight" 20
e2e_assert_text "$EXPECT lb"
e2e_screenshot 01-metrics-weight

echo "e2e: PASS — metrics landing shows Weight $EXPECT lb (latest from CouchDB)"
