#!/usr/bin/env bash
# health hips metric — hips is a first-class type: the Metrics landing
# shows the seeded Hips card beside Waist, the add-reading form offers
# the Hips chip, picking it puts the amount field in inches, and the
# saved reading stores unit "inches" and renders on the landing.
. "$(dirname "${BASH_SOURCE[0]}")/env.sh"

PKG="${E2E_PKG:?}"

hc_start_backend

RUN_ID=$(date +%s)
# Seeds sit in the PREVIOUS hour: the reading saved below gets its
# timestamp from the EMULATOR's clock, which can lag the host by tens of
# minutes on a pooled AVD, and a same-hour seed would then be in the app's
# future and beat the saved reading on the landing.
SEED_HH=$(date -u -d '1 hour ago' +%Y-%m-%dT%H)
HC_SEED "{\"dbs\": {
  \"metrics\": [
    {\"_id\": \"seed-waist-$RUN_ID\", \"type\": \"waist\", \"amount\": 42,
     \"unit\": \"inches\", \"timestamp\": \"${SEED_HH}:30:00.000Z\"},
    {\"_id\": \"seed-hips-$RUN_ID\", \"type\": \"hips\", \"amount\": 41,
     \"unit\": \"inches\", \"timestamp\": \"${SEED_HH}:20:00.000Z\"}
  ]
}}"

HC_LAUNCH

# "Metrics" appears only in the bottom nav from the Today screen.
e2e_tap_text "Metrics"
e2e_wait_text "Waist" 20
e2e_assert_text "42 in"
e2e_assert_text "Hips"
e2e_assert_text "41 in"
e2e_screenshot 07-metrics-hips-landing

# The add-reading form offers the Hips chip; picking it switches the
# amount field to inches ("Amount (in)").
e2e_tap_text "Add reading"
e2e_wait_text "Type" 20
e2e_assert_text "Waist"
e2e_assert_text "Hips"
e2e_tap_text "Hips"
e2e_wait_text "Amount (in)" 10
e2e_screenshot 07-metrics-hips-form

# Save a real hips reading; the fixed unit must ride along as "inches".
# The amount field is the first EditText in the form (the note field
# follows it); tap it and type, the label alone may sit on the border.
XY=$(e2e_dump | python3 -c '
import re, sys
xml = sys.stdin.read()
for node in re.finditer(r"<node [^>]*>", xml):
    tag = node.group(0)
    if "android.widget.EditText" not in tag:
        continue
    bm = re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", tag)
    if bm:
        x1, y1, x2, y2 = map(int, bm.groups())
        print((x1 + x2) // 2, (y1 + y2) // 2)
        sys.exit(0)
sys.exit("amount field not found")
') || exit 1
adb_e shell input tap $XY
sleep 1
adb_e shell input text "43.5"
sleep 1
e2e_tap_text "Save"
e2e_wait_text "Saved Hips" 30

# The landing reflects the new latest hips reading. On failure, print the
# double's docs so the saved doc's presence/shape is in the artifacts.
HC_DOCS metrics >"$E2E_OUT/docs-at-wait.json" || true
e2e_wait_text "43.5 in" 20
e2e_screenshot 07-metrics-hips-saved

# The stored doc carries the fixed unit, not the typed field's absence.
HC_DOCS metrics | E2E_TARGET="hips" python3 -c '
import json, os, sys
docs = json.load(sys.stdin)
hips = [d for d in docs if d.get("type") == "hips"]
assert hips, "no hips doc stored"
assert any(d.get("unit") == "inches" and abs(d.get("amount", 0) - 43.5) < 1e-9
           for d in hips), f"no 43.5-inch hips doc: {hips}"
print("e2e: hips doc stored with unit inches")'

echo "e2e: PASS, hips renders on the landing, the form offers it, and it saves in inches"
