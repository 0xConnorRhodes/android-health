#!/usr/bin/env bash
# health today targets dialog — the gear on the Today screen opens the
# "Daily targets" dialog; the scenario SAVES a new target and the write must
# land in the double's app-settings database (the write half of the dialog,
# plus the pre-seeded value shown on open).
. "$(dirname "${BASH_SOURCE[0]}")/../env.sh"

PKG="${E2E_PKG:?}"

hc_start_backend

RUN_ID=$(date +%s)
HC_SEED "{\"dbs\": {
  \"app-settings\": {\"targets\": {\"target_calories\": 1800}},
  \"food-log\": [
    {\"_id\": \"seed-log-$RUN_ID\", \"name\": \"Banana\", \"type\": \"food\",
     \"amount\": 1, \"unit\": \"servings\", \"nutrition\": {\"calories\": 232},
     \"timestamp\": \"$(date -u +%Y-%m-%dT%H):00:00.000Z\"}
  ]
}}"

HC_LAUNCH

# Gear icon (content-desc "Settings") opens the targets dialog. Careful:
# the bottom nav also has a "Settings" tab; tap the dialog-opening gear by
# its content-desc on the Today screen itself (the first match from one
# dump is the top bar's gear, the nav sits below it).
e2e_tap_desc "Settings"
e2e_wait_text "Daily targets" 20

# All four fields present.
e2e_assert_text "Calories"
e2e_assert_text "Protein (g, optional)"
e2e_assert_text "Fat (g, optional)"
e2e_assert_text "Carbs (g, optional)"
# Overlay reachability (lib.sh): the dialog's primary action sits outside
# its field list and must be fully on screen with no scrolling.
e2e_assert_fully_visible "Save"

# The calories field carries the seeded target: an EditText whose text is
# exactly "1800".
e2e_dump | python3 -c '
import re, sys
xml = sys.stdin.read()
for node in re.finditer(r"<node [^>]*>", xml):
    tag = node.group(0)
    if "android.widget.EditText" not in tag:
        continue
    m = re.search(r"text=\"([^\"]*)\"", tag)
    if m and m.group(1) == "1800":
        sys.exit(0)
sys.exit("e2e: FAIL, no EditText with text 1800 in targets dialog")
'
e2e_screenshot 01-targets-dialog

# Write half: clear the calories field and save a new target, then require
# the new value in the double's app-settings doc. The field is located by
# its current text ("1800") and tapped first, so the DEL keys land there.
XY=$(e2e_dump | E2E_TARGET="1800" python3 -c '
import os, re, sys
xml = sys.stdin.read()
target = os.environ["E2E_TARGET"]
for node in re.finditer(r"<node [^>]*>", xml):
    tag = node.group(0)
    if "android.widget.EditText" not in tag:
        continue
    m = re.search(r"text=\"([^\"]*)\"", tag)
    if m and m.group(1) == target:
        bm = re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", tag)
        if bm:
            x1, y1, x2, y2 = map(int, bm.groups())
            print((x1 + x2) // 2, (y1 + y2) // 2)
            sys.exit(0)
sys.exit("calories field not found")
') || exit 1
adb_e shell input tap $XY
sleep 1
for _ in 1 2 3 4 5 6; do adb_e shell input keyevent 67; done   # DEL clears
adb_e shell input text "2100"
sleep 1
e2e_tap_text "Save"
sleep 2

python3 - "$RUN_ID" <<'PY'
import json, subprocess, sys
state = json.loads(subprocess.check_output(["curl", "-s", "http://127.0.0.1:8793/__state"]))
dbs = {name: docs for name, docs in state.items()}
docs = None
for name in dbs:
    if name.endswith("app-settings"):
        docs = dbs[name]["docs"]
if not docs:
    sys.exit("e2e: FAIL, no app-settings doc in the double after Save")
doc = docs[0]
if doc.get("target_calories") != 2100:
    sys.exit(f"e2e: FAIL, app-settings target_calories is {doc.get('target_calories')!r}, expected 2100")
print("e2e: app-settings doc updated: target_calories=2100")
PY

e2e_screenshot 02-after-save

echo "e2e: PASS — targets dialog reads the seeded target and the Save write lands in the double"
