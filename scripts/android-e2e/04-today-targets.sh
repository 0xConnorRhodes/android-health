#!/usr/bin/env bash
# health today targets dialog — the gear on the Today screen opens the
# "Daily targets" dialog with the four target fields (calories + optional
# protein/fat/carbs grams), showing the configured target
# (the app-settings doc "targets").
# READ-ONLY: the dialog is dismissed with Cancel — Save is never tapped, so
# nothing is written to app-settings or anywhere else. No test data
# is created by this scenario.
. "$(dirname "${BASH_SOURCE[0]}")/../lib.sh"

PKG="${E2E_PKG:?}"

e2e_launch "$PKG/.MainActivity"
e2e_wait_text "FOOD" 30

# Gear icon (content-desc "Settings") opens the targets dialog.
e2e_tap_text "Settings"
e2e_wait_text "Daily targets" 20

# All four fields present.
e2e_assert_text "Calories"
e2e_assert_text "Protein (g, optional)"
e2e_assert_text "Fat (g, optional)"
e2e_assert_text "Carbs (g, optional)"
# Overlay reachability (lib.sh): the dialog's primary action sits outside
# its field list and must be fully on screen with no scrolling.
e2e_assert_fully_visible "Save"

# The calories field carries the configured target: an EditText whose text
# is the configured value.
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
sys.exit("e2e: FAIL — no EditText with text 1800 in targets dialog")
'
e2e_screenshot 01-targets-dialog

# Dismiss without saving; the dialog must be gone.
e2e_tap_text "Cancel"
if e2e_wait_text "Daily targets" 5 2>/dev/null; then
    echo "e2e: FAIL — targets dialog still open after Cancel" >&2
    exit 1
fi
e2e_screenshot 02-after-cancel

echo "e2e: PASS — targets dialog shows Calories 1800, dismissed via Cancel (no write)"
