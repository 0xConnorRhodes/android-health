#!/usr/bin/env bash
# health metrics landing — the Metrics tab lists the latest reading per type
# against the real metrics-db database (read-only: no taps into history,
no FAB). The DB holds exactly one reading, so the
landing must show "Weight" with a value label.
. "$(dirname "${BASH_SOURCE[0]}")/../lib.sh"

PKG="${E2E_PKG:?}"

e2e_launch "$PKG/.MainActivity"
e2e_wait_text "Food" 30

# "Metrics" appears only in the bottom nav from the Today screen.
e2e_tap_text "Metrics"
e2e_wait_text "Weight" 20
e2e_assert_text "$WEIGHT_LABEL"
e2e_screenshot 01-metrics-weight

echo "e2e: PASS, metrics landing shows the weight label"
