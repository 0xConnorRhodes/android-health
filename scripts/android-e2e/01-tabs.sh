#!/usr/bin/env bash
# health tabs — the four-tab bottom nav exists and each tab lands on its
# screen, over the seeded local double (read-only scenario: taps and
# assertions only).
. "$(dirname "${BASH_SOURCE[0]}")/../env.sh"

PKG="${E2E_PKG:?}"

hc_start_backend

# Seed: one library food, one logged food for today, one metric reading, so
# every screen has content to render.
RUN_ID=$(date +%s)
HC_SEED "{\"dbs\": {
  \"food-library\": [
    {\"_id\": \"seed-banana-$RUN_ID\", \"name\": \"Banana\", \"type\": \"food\",
     \"serving\": \"1 medium\", \"description\": \"\", \"aliases\": [],
     \"nutrition\": {\"calories\": 232, \"protein_g\": 8.6, \"fat_g\": 4.2, \"carbs_g\": 23},
     \"nutritionSource\": \"\", \"restaurant\": \"\", \"ingredients\": [],
     \"maxDosage\": \"\", \"tags\": [], \"notes\": \"\"}
  ],
  \"food-log\": [
    {\"_id\": \"seed-log-$RUN_ID\", \"name\": \"Banana\", \"type\": \"food\",
     \"amount\": 1, \"unit\": \"servings\", \"nutrition\": {\"calories\": 232},
     \"timestamp\": \"$(date -u +%Y-%m-%dT%H):00:00.000Z\"}
  ],
  \"metrics\": [
    {\"_id\": \"seed-weight-$RUN_ID\", \"type\": \"weight\", \"amount\": 172,
     \"unit\": \"lb\", \"timestamp\": \"$(date -u +%Y-%m-%dT%H):30:00.000Z\"}
  ]
}}"

HC_LAUNCH

# Exact-match node center (lib.sh's e2e_node_center is substring-based and
# "Log"/"Metrics" collide with screen titles like "Log a food").
tap_tab() { # LABEL
    local xy
    xy=$(e2e_dump | E2E_TARGET="$1" python3 -c '
import os, re, sys
xml = sys.stdin.read()
target = os.environ["E2E_TARGET"]
for node in re.finditer(r"<node [^>]*>", xml):
    tag = node.group(0)
    tm = re.search(r"text=\"([^\"]*)\"", tag)
    dm = re.search(r"content-desc=\"([^\"]*)\"", tag)
    if target in (tm and tm.group(1), dm and dm.group(1)):
        bm = re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", tag)
        if not bm:
            continue
        x1, y1, x2, y2 = map(int, bm.groups())
        print((x1 + x2) // 2, (y1 + y2) // 2)
        sys.exit(0)
sys.exit(f"node not found: {target}")
') || return 1
    adb_e shell input tap $xy
}

# Today lands first: the FOOD section header (SectionHeader uppercases) and
# the seeded log entry are on screen.
e2e_assert_text "Today"
e2e_screenshot 01-today

# Log -> its own screen.
tap_tab "Log"
e2e_wait_text "Log a food" 15
e2e_screenshot 02-log

# Library -> its own screen, showing the seeded catalog entry.
tap_tab "Library"
e2e_wait_text "Food library" 15
e2e_wait_text "Banana" 15
e2e_screenshot 03-library

# Metrics -> its own screen (title string equals the tab label, so use the
# add-reading FAB's icon content-desc as the landing marker instead).
tap_tab "Metrics"
e2e_wait_text "Add reading" 15
e2e_wait_text "Weight" 15
e2e_screenshot 04-metrics

# Settings -> its own screen.
tap_tab "Settings"
e2e_wait_text "CouchDB connection" 15
e2e_screenshot 05-settings

# Back to Today.
tap_tab "Today"
e2e_wait_text "FOOD" 15

echo "e2e: PASS — four data tabs plus Settings present, each lands on its screen"
