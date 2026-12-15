#!/usr/bin/env bash
# health metrics landing — the Metrics tab lists the latest reading per type
# against the seeded local double (read-only: no taps into history, no FAB).
# One synthetic weight reading is seeded; the landing must show it.
. "$(dirname "${BASH_SOURCE[0]}")/../env.sh"

PKG="${E2E_PKG:?}"

hc_start_backend

RUN_ID=$(date +%s)
HC_SEED "{\"dbs\": {
  \"metrics\": [
    {\"_id\": \"seed-weight-$RUN_ID\", \"type\": \"weight\", \"amount\": 172,
     \"unit\": \"lb\", \"timestamp\": \"$(date -u +%Y-%m-%dT%H):30:00.000Z\"},
    {\"_id\": \"seed-temp-$RUN_ID\", \"type\": \"temperature\", \"amount\": 98.6,
     \"unit\": \"F\", \"timestamp\": \"$(date -u +%Y-%m-%dT%H):20:00.000Z\"}
  ]
}}"

HC_LAUNCH

# "Metrics" appears only in the bottom nav from the Today screen.
e2e_tap_text "Metrics"
e2e_wait_text "Weight" 20
e2e_assert_text "172 lb"
e2e_assert_text "98.6 F"
e2e_screenshot 01-metrics-weight

echo "e2e: PASS, metrics landing shows the latest reading per type from the double"
