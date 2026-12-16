#!/usr/bin/env bash
# health day ordering — the day view (Today) lists the day's entries NEWEST
# FIRST: most recent at the top, least recent at the bottom, by timestamp.
#
# Data: three clearly-named probe entries are written into the local double's
# daily-log database for a day THREE DAYS IN THE FUTURE (no other entries
# can exist there) at 08:15, 12:30 and 17:45 America/Chicago, so the day
# view contains exactly the probes. The date is reached with the Next-day
# button. Probe bounds in the uiautomator dump must order Late above Mid
# above Early, the date header must sit fully below the status bar (no
# overlap), and probes are deleted afterwards (trap + start-of-run purge +
# zero-left check). Probe names "E2E Order ...", type e2e_day_order_probe.
#
# Postures: asserted unfolded, then folded and unfolded again on fold AVDs,
# each posture gets a screenshot, a status-bar legibility pixel check, and
# the same ordering + overlap assertions (skipped on non-foldable AVDs).
. "$(dirname "${BASH_SOURCE[0]}")/env.sh"

PKG="${E2E_PKG:?}"

hc_start_backend

RUN_ID=$(date +%s)
PROBE_TYPE="e2e_day_order_probe"

# Target Chicago-local date = today + 3 days, and the three probe instants
# (08:15 / 12:30 / 17:45 local) as UTC ISO timestamps, plus the date-header
# label the app renders for a non-today day ("EEE, MMM d", e.g. Mon, Nov 23).
read -r TARGET_DATE EARLY_TS MID_TS LATE_TS TARGET_LABEL <<< "$(python3 - <<PY
from datetime import datetime, timedelta, timezone
from zoneinfo import ZoneInfo
chi = ZoneInfo("America/Chicago")
d = (datetime.now(chi) + timedelta(days=3)).date()
def ts(h, m):
    return datetime(d.year, d.month, d.day, h, m, tzinfo=chi) \
        .astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.000Z")
print(d.isoformat(), ts(8, 15), ts(12, 30), ts(17, 45),
      f"{d.strftime('%a, %b')} {d.day}")
PY
)"
EARLY_NAME="E2E Order Early $RUN_ID"
MID_NAME="E2E Order Mid $RUN_ID"
LATE_NAME="E2E Order Late $RUN_ID"

purge_probes() {
    HC_DOCS food-log | python3 -c '
import json, sys
for d in json.load(sys.stdin):
    if d.get("type") == "e2e_day_order_probe":
        print(d["_id"])
' | while IFS= read -r id; do hc_del_doc food-log "$id"; done
    return 0
}

hc_del_doc() { # SUFFIX ID — best-effort delete through the double
    local rev
    rev=$(HC_DOCS "$1" | python3 -c '
import json, sys
for d in json.load(sys.stdin):
    if d.get("_id") == sys.argv[1]:
        print(d.get("_rev", ""))
        break
' "$2")
    if [ -n "$rev" ]; then
        # The doc routes are auth-enforced (the whole point of the double);
        # the control endpoints are not, so this delete carries credentials.
        curl -s -o /dev/null -u "$HC_USER:$HC_PASS" -X DELETE \
            "$HC_BASE/$HC_PREFIX$1/$(urlescape "$2")?rev=$rev"
    fi
    return 0
}

urlescape() { python3 -c 'import urllib.parse,sys; print(urllib.parse.quote(sys.argv[1], safe=""))' "$1"; }

insert_probe() { # ID NAME TIMESTAMP
    HC_PUT food-log "[{\"_id\":\"$1\",\"name\":\"$2\",\"type\":\"$PROBE_TYPE\",\"amount\":1,\"unit\":\"\",\"timestamp\":\"$3\",\"nutrition\":{\"calories\":0}}]"
}

# Ordering + status-bar overlap in the CURRENT posture: the three probe
# cards must be composed, ordered Late (newest, 17:45) above Mid (12:30)
# above Early (08:15), and the date header must start below the status bar.
assert_newest_first() { # LABEL
    local label="$1" sb
    sb=$(e2e_status_bar_height); sb="${sb:-0}"
    e2e_dump | E2E_SB_H="$sb" EARLY="$EARLY_NAME" MID="$MID_NAME" LATE="$LATE_NAME" \
        DATE_LABEL="$TARGET_LABEL" LABEL="$label" python3 -c '
import os, re, sys
label = os.environ["LABEL"]
xml = sys.stdin.read()
want = {"early": os.environ["EARLY"], "mid": os.environ["MID"], "late": os.environ["LATE"]}
found = {}
for node in re.finditer(r"<node [^>]*>", xml):
    tag = node.group(0)
    tm = re.search(r"text=\"([^\"]*)\"", tag)
    bm = re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", tag)
    if not (tm and bm):
        continue
    x1, y1, x2, y2 = map(int, bm.groups())
    for key, name in want.items():
        if tm.group(1) == name:
            found[key] = y1
if set(found) != set(want):
    sys.exit(f"e2e: FAIL [{label}] probe cards not all composed: found {sorted(found)} of {sorted(want)}")
late_y, mid_y, early_y = found["late"], found["mid"], found["early"]
if not (late_y < mid_y < early_y):
    sys.exit(f"e2e: FAIL [{label}] not newest-first: late y={late_y}, mid y={mid_y}, early y={early_y}")
sb = int(os.environ["E2E_SB_H"])
hdr = re.search(r"text=\"" + re.escape(os.environ["DATE_LABEL"]) + r"\"[^>]*bounds=\"\[(\d+),(\d+)\]", xml)
if hdr is None:
    sys.exit(f"e2e: FAIL [{label}] date header not found")
if int(hdr.group(2)) <= sb:
    sys.exit(f"e2e: FAIL [{label}] date header under the status bar (bottom {hdr.group(2)} <= sb {sb})")
print(f"e2e: [{label}] newest-first ok (late y={late_y} < mid y={mid_y} < early y={early_y}); header below bar")
'
}

# --- clean slate ------------------------------------------------------------
purge_probes
adb_e shell am force-stop "$PKG"
adb_e shell wm size reset >/dev/null 2>&1 || true
adb_e shell wm density reset >/dev/null 2>&1 || true

HC_SEED '{"dbs": {}}'
insert_probe "e2e-order-early-$RUN_ID" "$EARLY_NAME" "$EARLY_TS"
insert_probe "e2e-order-mid-$RUN_ID" "$MID_NAME" "$MID_TS"
insert_probe "e2e-order-late-$RUN_ID" "$LATE_NAME" "$LATE_TS"
trap purge_probes EXIT

# --- leg 1: navigate to the probe day, assert ordering (unfolded) -----------
HC_LAUNCH
# Day view starts on today; step to today+3 via the Next-day buttons.
e2e_tap_text "Next day"; sleep 1
e2e_tap_text "Next day"; sleep 1
e2e_tap_text "Next day"; sleep 1
e2e_wait_text "$TARGET_LABEL" 15
assert_newest_first unfolded
e2e_screenshot_matching_display 01-day-ordering
e2e_assert_status_bar_legible "$E2E_OUT/01-day-ordering.png" day-ordering

# --- leg 2: fold posture (fold AVDs only) ------------------------------------
STATE=$(adb_e shell cmd device_state print-state 2>/dev/null | tr -dc '0-9')
if [ -n "$STATE" ]; then
    adb_e emu fold; sleep 4
    e2e_wait_text "$TARGET_LABEL" 15
    assert_newest_first folded
    e2e_screenshot_matching_display 02-folded-ordering
    e2e_assert_status_bar_legible "$E2E_OUT/02-folded-ordering.png" folded-ordering
    adb_e emu unfold; sleep 5
    e2e_wait_text "$TARGET_LABEL" 15
    assert_newest_first unfolded-again
    e2e_screenshot_matching_display 03-unfolded-ordering
    e2e_assert_status_bar_legible "$E2E_OUT/03-unfolded-ordering.png" unfolded-ordering
fi

# --- cleanup is verified -----------------------------------------------------
purge_probes
sleep 1
LEFT=$(HC_DOCS food-log | python3 -c '
import json, sys
print(sum(1 for d in json.load(sys.stdin) if d.get("type") == "e2e_day_order_probe"))
')
[ "$LEFT" = "0" ] || { echo "e2e: $LEFT probe doc(s) left in the double" >&2; exit 1; }

echo "e2e: PASS, day view newest-first ($TARGET_DATE: late 17:45 on top, mid 12:30, early 08:15 at bottom)"
