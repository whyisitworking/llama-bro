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

# a label that lives only in an area's string file, not in strings.xml nor in Kotlin (D264)
grep -q '>Add one for…<' "$here/../../app/src/main/res/values/strings_models.xml" || bad "the planted label moved"
cat > "$S/area.py" <<'PY'
p.tap_text("Add one for…", exact=True)
PY
if out="$(python3 "$check" "$S/area.py")"; then ok "a label in an area's string file is found"; else echo "$out"; bad "area file"; fi

# the Macrobenchmarks too: they run only on the phone, and once waited for a label the app had lost (D252)
bench="$here/../../benchmark/src"
if out="$(python3 "$check" --kotlin "$bench")"; then ok "the benchmarks' tags and labels are all in the app"; else echo "$out"; bad "the benchmarks"; fi

# a benchmark that waits for the card's old "Advanced", a tag nobody sets, through a constant, and one the app has
mkdir -p "$S/bench"
cat > "$S/bench/Planted.kt" <<'KT'
private const val GONE = "no_such_tag"
fun MacrobenchmarkScope.planted() {
    device.wait(Until.hasObject(By.text("Advanced")), 1)
    device.findObject(By.res(GONE)).click()
    device.findObject(By.res("chat_list")).click()
}
KT
out="$(python3 "$check" --kotlin "$S/bench")"
[ $? -ne 0 ] && ok "a benchmark looking for what the app hasn't got fails" || bad "the planted benchmark passed"
[ "$(grep -c ': no ' <<< "$out")" = 2 ] && ok "each missing benchmark name is named, and only those" || { echo "$out"; bad "named"; }

exit $fails
