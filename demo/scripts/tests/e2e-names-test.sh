#!/usr/bin/env bash
# The real-model journey looks only for tags and labels the app has (e2e/names_check.py), and the check itself still
# catches one it doesn't: no phone needed.
# usage: bash demo/scripts/tests/e2e-names-test.sh
here="$(cd "$(dirname "$0")" && pwd)"
check="$here/../e2e/names_check.py"
S="$(mktemp -d)"; trap 'rm -rf "$S"' EXIT
fails=0
ok() { echo "ok   $1"; }
bad() { echo "FAIL $1"; fails=1; }

if out="$(python3 "$check")"; then ok "the journey's tags and labels are all in the app"; else echo "$out"; bad "the journey"; fi

# a journey that looks for a tag, a whole label and a label the app hasn't got
cat > "$S/journey.py" <<'PY'
p.wait(20, tag="no_such_tag")
p.tap_text("No such label anywhere", exact=True)
p.wait(20, text="Nor this one either")
p.wait(20, tag="chat_screen")
PY
out="$(python3 "$check" "$S/journey.py")"
[ $? -ne 0 ] && ok "a journey looking for what the app hasn't got fails" || bad "the planted names passed"
[ "$(grep -c ': no ' <<< "$out")" = 3 ] && ok "each missing name is named, and only those" || { echo "$out"; bad "named"; }

exit $fails
