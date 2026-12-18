#!/usr/bin/env bash
# Exercises perf.py's heap budget on a hand-written heap-alloc.json: no phone needed. The budget reads the heap kept
# after each run's collection, not the run's peak, which includes garbage not yet collected (F247, D286).
# usage: bash demo/scripts/tests/perf-test.sh
here="$(cd "$(dirname "$0")" && pwd)"
S="$(mktemp -d)"; trap 'rm -rf "$S"' EXIT
fails=0
ok() { echo "ok   $1"; }
bad() { echo "FAIL $1"; fails=1; }
perf() { python3 "$here/../perf.py" "$@" --classes StreamingBenchmark 2>&1; }
heap_line() { grep "Java heap kept"; }

# a stream whose peaks caught garbage (120 MB) while the app kept 29 MB: the budget passes on what is kept
echo '{"javaHeapAllocatedPeakKb": [122880, 30720, 92160], "javaHeapKeptKb": [29696, 29696, 29696]}' > "$S/kept.json"
out="$(perf "$S/kept.json")"
[[ "$(heap_line <<< "$out")" == "PASS"*": 29.000 (budget <= 64)" ]] && ok "the budget reads the kept heap" ||
    bad "the budget reads the kept heap: $(heap_line <<< "$out")"
[[ "$out" == *"INFO     Java heap peak while streaming"*": 90.0"* ]] && ok "the peak is shown, not gated" ||
    bad "the peak is shown: $out"

# a kept heap over the budget misses
echo '{"javaHeapAllocatedPeakKb": [70000], "javaHeapKeptKb": [70000]}' > "$S/over.json"
[[ "$(perf "$S/over.json" | heap_line)" == "MISS"* ]] && ok "a kept heap over 64 MB misses" || bad "over the budget"

# a file from before the kept heap was read is missing the value, never scored on its peaks
echo '{"javaHeapAllocatedPeakKb": [30000]}' > "$S/old.json"
[[ "$(perf "$S/old.json" | heap_line)" == "MISSING"* ]] && ok "peaks alone are not scored" || bad "peaks alone"

exit $fails
