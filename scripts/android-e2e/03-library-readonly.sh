#!/usr/bin/env bash
# health library read-only — the Library tab shows the real food catalog
# (food-catalog, 87 foods) and offers NO create or edit affordance:
# the catalog's source of truth is the notes org files, synced one-way into
# CouchDB. Read-only scenario: assertions and one scroll, never a row tap
# (a tap opens the log-a-food amount dialog — still read-only, but unneeded).
. "$(dirname "${BASH_SOURCE[0]}")/../lib.sh"

PKG="${E2E_PKG:?}"

e2e_launch "$PKG/.MainActivity"
e2e_wait_text "FOOD" 30

e2e_tap_text "Library"
e2e_wait_text "Food library" 20

# Catalog loaded: the list is sorted by name, so the alphabetically-first
# food must be on screen (the app shows live data).
e2e_wait_text "Example Protein Bar" 20
e2e_screenshot 01-library-list

# No create/edit affordance anywhere on the screen: check every text and
# content-desc in the dump against the forbidden set (exact matches, so a
# food name merely CONTAINING e.g. "bar" can never trip it).
e2e_dump | python3 -c '
import re, sys
xml = sys.stdin.read()
vals = []
for node in re.finditer(r"<node [^>]*>", xml):
    tag = node.group(0)
    for attr in ("text", "content-desc"):
        m = re.search(attr + r"=\"([^\"]*)\"", tag)
        if m and m.group(1):
            vals.append(m.group(1))
forbidden = {"Add", "Add reading", "Add food", "Edit", "Create", "New",
             "Delete", "Delete selected", "Log it", "Amount (servings)",
             "Rename", "Remove"}
hits = sorted(v for v in vals if v in forbidden)
if hits:
    sys.exit("e2e: FAIL — library shows create/edit affordance(s): " + ", ".join(hits))
print("e2e: no create/edit affordance on library screen")
'

# And exactly one EditText (the search field) — an edit form would add more.
n_edit=$(e2e_dump | grep -o 'class="android.widget.EditText"' | wc -l)
if [ "$n_edit" -ne 1 ]; then
    echo "e2e: FAIL — expected 1 EditText (search) on library, found $n_edit" >&2
    exit 1
fi

e2e_screenshot 02-library-readonly

echo "e2e: PASS — library lists foods with no create/edit affordance"
