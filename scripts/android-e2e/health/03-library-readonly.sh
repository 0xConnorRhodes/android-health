#!/usr/bin/env bash
# health library read-only — the Library tab shows the seeded food catalog
# and offers NO create or edit affordance: the catalog's source of truth
# lives outside the app (seeded externally, one-way into CouchDB).
# Read-only scenario: assertions and one search, never a row tap
# (a tap opens the log-a-food amount dialog, still read-only, but unneeded).
. "$(dirname "${BASH_SOURCE[0]}")/env.sh"

PKG="${E2E_PKG:?}"

hc_start_backend

RUN_ID=$(date +%s)
HC_SEED "{\"dbs\": {
  \"food-library\": [
    {\"_id\": \"seed-a-$RUN_ID\", \"name\": \"Banana\", \"type\": \"food\",
     \"serving\": \"1 medium\", \"description\": \"\", \"aliases\": [],
     \"nutrition\": {\"calories\": 232}, \"nutritionSource\": \"\",
     \"restaurant\": \"\", \"ingredients\": [], \"maxDosage\": \"\", \"tags\": [], \"notes\": \"\"},
    {\"_id\": \"seed-b-$RUN_ID\", \"name\": \"Oatmeal\", \"type\": \"food\",
     \"serving\": \"1 bowl\", \"description\": \"\", \"aliases\": [],
     \"nutrition\": {\"calories\": 150}, \"nutritionSource\": \"\",
     \"restaurant\": \"\", \"ingredients\": [], \"maxDosage\": \"\", \"tags\": [], \"notes\": \"\"},
    {\"_id\": \"seed-c-$RUN_ID\", \"name\": \"Ibuprofen\", \"type\": \"medicine\",
     \"serving\": \"1 tablet\", \"description\": \"\", \"aliases\": [],
     \"nutrition\": {}, \"nutritionSource\": \"\",
     \"restaurant\": \"\", \"ingredients\": [], \"maxDosage\": \"\", \"tags\": [], \"notes\": \"\"}
  ]
}}"

HC_LAUNCH

e2e_tap_text "Library"
e2e_wait_text "Food library" 20

# Catalog loaded: the list is sorted by name, so the alphabetically-first
# food must be on screen.
e2e_wait_text "Banana" 20
e2e_screenshot 01-library-list

# Search narrows to the match (and finds the medicine by name too). The
# field's placeholder ("Search library…") is what the dump exposes.
e2e_tap_text "Search library…"
adb_e shell input text "Ibuprofen"
sleep 2
e2e_wait_text "Ibuprofen" 15
e2e_screenshot 02-library-search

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
    sys.exit("e2e: FAIL, library shows create/edit affordance(s): " + ", ".join(hits))
print("e2e: no create/edit affordance on library screen")
'

# And exactly two EditTexts (search field + the IME-less query) max: an
# edit form would add more. The library is browse-and-log only.
n_edit=$(e2e_dump | grep -o 'class="android.widget.EditText"' | wc -l)
if [ "$n_edit" -gt 2 ]; then
    echo "e2e: FAIL — expected at most 2 EditTexts on library (search), found $n_edit" >&2
    exit 1
fi

e2e_screenshot 03-library-readonly

echo "e2e: PASS — library lists seeded foods with no create/edit affordance"
