#!/usr/bin/env bash
# The demo app's verification in one command.
#   unit      JVM tests of :designsystem (tokens, theme mapping, contrast, and the samples' screenshots compared
#             with the goldens, D178; CI runs Linux and skips the comparison, the goldens being macOS renders) and :app
#   lint      Android lint on :app and :designsystem, warnings as errors
#   assemble  debug APK, the minified (R8) release APK signed with the debug key, and the device-test APKs
#   ds        the component library's gates: the Compose compiler's stability report (scripts/stability.py), and the
#             design-system lint rule (demo/lint, D113): sizes, colours and type roles from the theme, screens from components
#   quality   ktlint and detekt over every Kotlin module (the root build's `qualityCheck`)
#   scripts   this script's own tests against a stub adb, no device (scripts/tests/*-test.sh): the step time limit,
#             and that the real-model journey and the Macrobenchmarks look only for tags and labels the app has
#             (e2e/names_check.py)
#   device    (--device) :designsystem's and :app's instrumented tests on the
#             device or emulator named in DEMO_DEVICE (the demo's tests use a fake engine, so an arm64 emulator will do)
#   journey   (--device) the journeys (androidTest/.../journey): whole-app stories over a fake engine; the system's
#             notification question is asked once per install, so `NotificationDeniedJourney` runs first on a fresh
#             install and the rest on another
#   monkey    (--device) three seeds of random input at the app (androidTest/.../monkey); no crash, no ANR
#   coverage  the merged unit and device JaCoCo reports against the floors (scripts/coverage.py); run after device
#   perf      (--device --perf) the Macrobenchmarks on the phone against the budgets, one class at a
#             time, each after the phone's thermal status is 2 or lower (scripts/perf.py); about an hour, so
#             it never runs by default; the results and Perfetto traces are kept in demo/build/check/perf
#   real      (--device --real) the end-to-end journey on the phone with real models from huggingface.co
#             (scripts/e2e/real_model_e2e.py): long (about 30 to 45 minutes) and it downloads about 4 GB, so it is NOT
#             a routine gate (docs/testing.md: a step that passed once is not repeated; device runs are short; ask first);
#             the log, results and pictures are kept in demo/build/check/real
#   map       every test the requirement map names exists and passed in the latest results (scripts/map_check.py)
#
# The fake hub listens on ports the OS picks (F159); --device first checks that no other session uses the device
# (sdk/scripts/device-preflight.sh, F150), holds it until the end, and stops the demo app when the device steps end.
#
# A step that outlasts its time limit fails with "timed out after N min" instead of hanging: the processes it started are
# stopped and the run goes on. A device step (device, journey, monkey, coverage, perf, real) first saves the Java thread
# dump, logcat and top activity in demo/build/check/<step>-timeout, and its apps and the adb forwards and reverses are
# stopped after. A hung test's process belongs to the Gradle daemon, so Gradle itself limits each demo test task to 10
# minutes (build.gradle.kts). DEMO_STEP_TIMEOUT_MIN sets one limit for every
# step, DEMO_STEP_TIMEOUT_MIN_<STEP> for one (0: none); details in scripts/step-timeout.sh.
#
# usage: demo/scripts/check.sh [--device [--perf] [--real]] [--only step,step]
set -uo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
# shellcheck source=../../sdk/scripts/ports.sh
. "$root/sdk/scripts/ports.sh"
# shellcheck source=step-timeout.sh
. "$root/demo/scripts/step-timeout.sh"
logs="$root/demo/build/check"
mkdir -p "$logs"

steps="unit lint assemble ds quality scripts device journey monkey coverage map perf real"
device=0
perf=0
real=0
only=""
while [ $# -gt 0 ]; do
    case "$1" in
        --device) device=1 ;;
        --perf) perf=1 ;;
        --real) real=1 ;;
        --only)
            [ $# -ge 2 ] || { echo "--only needs a step list: $steps"; exit 2; }
            only="$2"; shift ;;
        *) echo "unknown argument: $1"; exit 2 ;;
    esac
    shift
done
if [ -n "$only" ]; then
    for step in $(echo "$only" | tr ',' ' '); do
        case " $steps " in
            *" $step "*) ;;
            *) echo "unknown step for --only: $step (steps: $steps)"; exit 2 ;;
        esac
    done
    # run() matches a comma list: a space list ("lint quality") once passed this check, ran nothing and said ALL PASS
    only="$(echo "$only" | tr -s ' ' ',')"
fi

step_limits_valid || exit 2
if [ $perf -eq 1 ] && [ $device -eq 0 ]; then echo "--perf needs --device"; exit 2; fi
if [ $real -eq 1 ] && [ $device -eq 0 ]; then echo "--real needs --device"; exit 2; fi

results=()
failed=0
skipped=0
# every package the device steps install or start: the debug and benchmark builds and their tests; never the release
# beside them (the person's own app)
demo_packages="com.suhel.llamabro.demo.debug com.suhel.llamabro.demo.debug.test com.suhel.llamabro.demo.designsystem.test
    com.suhel.llamabro.demo.benchmark com.suhel.llamabro.demo.benchmark.test"

# timed_out_text NAME LIMIT: what a timed-out step says, with where its evidence is when it has some (a device step)
timed_out_text() {
    local evidence=""
    [ -d "$logs/$1-timeout" ] && evidence="; evidence in $logs/$1-timeout"
    echo "timed out after $(step_limit_text "$2")$evidence"
}

# run_limited NAME LIMIT COMMAND...: the command's exit code, or 124 when LIMIT seconds pass first (step-timeout.sh);
# the evidence of a timed-out device step goes to $logs/NAME-timeout, and the log gets the message
run_limited() {
    local name="$1" limit="$2" pid wd rc serial="" flag="$logs/.$1.timeout"; shift 2
    local dir="$logs/$name-timeout"
    is_device_step "$name" && serial="${DEMO_DEVICE:-}"
    rm -rf "$dir" "$flag" "$flag.fired"
    "$@" > "$logs/$name.log" 2>&1 < /dev/null &
    pid=$!
    # shellcheck disable=SC2086
    watchdog "$pid" "$limit" "$flag" "$serial" "$dir" "$logs/hub-server.log" $demo_packages &
    wd=$!
    # a background job ignores Ctrl-C in a script: pass it on, and leave nothing behind
    trap 'kill_tree "$pid"; kill_tree "$wd"; exit 130' INT TERM
    wait "$pid"; rc=$?
    if [ -e "$flag.fired" ]; then
        wait "$wd"
        rc=124
        timed_out_text "$name" "$limit" >> "$logs/$name.log"
    else
        kill_tree "$wd"; wait "$wd" 2> /dev/null
    fi
    trap - INT TERM
    rm -f "$flag" "$flag.fired"
    return $rc
}

run() {  # run NAME COMMAND...: logs to $logs/NAME.log, records PASS, SKIP (exit 77: not run, or only partly), FAIL or, past the step's time limit, FAIL (timed out)
    local name="$1"; shift
    if [ -n "$only" ] && [[ ",$only," != *",$name,"* ]]; then return; fi
    local t0=$SECONDS rc=0 limit
    limit="$(step_limit_seconds "$name")"
    printf '%-10s ' "$name"
    if [ -n "$limit" ]; then
        run_limited "$name" "$limit" "$@" || rc=$?
    else
        "$@" > "$logs/$name.log" 2>&1 || rc=$?
    fi
    if [ $rc -eq 0 ]; then
        echo "PASS ($((SECONDS - t0)) s)"; results+=("PASS $name")
    elif [ $rc -eq 124 ] && [ -n "$limit" ]; then
        echo "FAIL ($((SECONDS - t0)) s): $(timed_out_text "$name" "$limit")"
        results+=("FAIL $name"); failed=1
        tail -15 "$logs/$name.log" | sed 's/^/    /'
    elif [ $rc -eq 77 ]; then
        echo "SKIP ($((SECONDS - t0)) s): $(tail -1 "$logs/$name.log")"; results+=("SKIP $name"); skipped=1
    else
        echo "FAIL ($((SECONDS - t0)) s): $logs/$name.log"; results+=("FAIL $name"); failed=1
        tail -15 "$logs/$name.log" | sed 's/^/    /'
    fi
}

gradle() { (cd "$root" && ./gradlew "$@"); }

# Global constraints, "Design system only": these never appear in :app's main sources.
step_ds() {
    gradle :demo:designsystem:compileReleaseKotlin --rerun || return 1
    python3 "$root/demo/scripts/stability.py" "$root/demo" || return 1
    # sizes, colours and type roles from the theme, and screens built from components: the lint rule of demo/lint
    # (D113), on the syntax tree with calls resolved
    gradle :demo:lint:test :demo:designsystem:lintDebug :demo:app:lintDebug
}

# no test ever touches the phone's radios, and the real-model run needs the network: a run stops when airplane mode is on
# (F117), instead of failing later in a way that looks like the app's fault
radios_on() { [ "$(adb -s "$1" shell settings get global airplane_mode_on 2>/dev/null | tr -d '\r')" = "0" ]; }

# The instrumented tests talk to the SDK's fake Hugging Face server (corpus demo/scripts/hub-corpus.json) through adb
# reverse, started by sdk/scripts/ports.sh's start_fake_hub on ports the OS picks (F159); the subshell's EXIT trap
# removes the reverses and stops it.
with_fake_hub() (
    local device="${DEMO_DEVICE:?set DEMO_DEVICE to the adb serial of the device or emulator}"
    adb -s "$device" get-state >/dev/null 2>&1 || { echo "the device $device is not connected"; return 1; }
    adb -s "$device" shell dumpsys window | grep -q "isKeyguardShowing=false" || { echo "the phone is locked: unlock it and run again"; return 1; }
    radios_on "$device" || { echo "airplane mode is on: switch it off and run again"; return 1; }
    export ANDROID_SERIAL="$device"
    start_fake_hub "$logs/hub-server.log" --corpus "$root/demo/scripts/hub-corpus.json" || return 1
    "$@"
)

journeys="com.suhel.llamabro.demo.journey"
monkeys="com.suhel.llamabro.demo.monkey"
denied="com.suhel.llamabro.demo.journey.NotificationDeniedJourney"
runner_arg() { echo "-Pandroid.testInstrumentationRunnerArguments.$1=$2"; }
# a test that hangs fails after 10 minutes instead of holding the gate for hours (F129)
per_test_limit="$(runner_arg timeout_msec 600000)"

# each connected run overwrites the device's coverage file: keep them all, and put them back for the report
kept="$logs/coverage"
device_coverage="$root/demo/app/build/outputs/code_coverage/debugAndroidTest/connected"
device_results="$root/demo/app/build/outputs/androidTest-results/connected"
keep_coverage() {
    # this run's results only: a stale file from an earlier run must not count as tests that ran
    rm -rf "$logs/results/$1"
    mkdir -p "$kept" "$logs/results/$1"
    cp "$device_results"/*/*.xml "$logs/results/$1/" 2>/dev/null
    # AGP 9.5 writes <device>/coverage_data/coverage.ec, earlier versions <device>/coverage.ec
    local file
    while IFS= read -r file; do
        cp "$file" "$kept/$1.ec"
    done < <(find "$device_coverage" -name coverage.ec 2>/dev/null)
    # a run that installed nothing (a full emulator) reports zero tests and a successful build: that is not a pass
    if ! grep -qsE 'tests="[1-9]' "$logs/results/$1"/*.xml; then
        echo "no $1 test ran (see $logs/$1.log: an install that failed?)"
        return 1
    fi
    return 0
}

device_tests() {
    rm -rf "$logs/results" "$kept"
    gradle :demo:designsystem:connectedDebugAndroidTest "$per_test_limit" || return 1
    # results and coverage are kept whether or not a test failed: the next run overwrites them
    gradle :demo:app:connectedDebugAndroidTest "$(runner_arg notPackage "$journeys,$monkeys")" "$per_test_limit"
    local status=$?
    keep_coverage device || return 1
    return $status
}

# skipped_tests DIR...: how many tests of the kept runs were skipped (an assumption that failed, as on a phone that
# refuses the test a permission, F150). A skip that names its counterpart ("... : sendAnImage runs instead") is not
# counted when that test passed in the same runs: the device drove the story the other way, so nothing is missing
skipped_tests() {
    python3 - "$@" <<'PY'
import glob, re, sys, xml.etree.ElementTree as ET
cases = [c for d in sys.argv[1:] for f in glob.glob(d + "/*.xml") for c in ET.parse(f).iter("testcase")]
passed = {c.get("name") for c in cases if not any(x.tag in ("failure", "error", "skipped") for x in c)}
def counted(case):
    skip = case.find("skipped")
    if skip is None:
        return False
    other = re.search(r"(\w+) runs instead", (skip.get("message") or "") + (skip.text or ""))
    return not (other and other.group(1) in passed)
print(sum(counted(c) for c in cases))
PY
}

journey_tests() {
    # a fresh install each (the gradle run uninstalls at its end): the system asks about notifications once
    gradle :demo:app:connectedDebugAndroidTest "$(runner_arg class "$denied")" "$per_test_limit"
    local status=$?
    keep_coverage denied || return 1
    [ $status -eq 0 ] || return $status
    gradle :demo:app:connectedDebugAndroidTest "$(runner_arg package "$journeys")" "$(runner_arg notClass "$denied")" "$per_test_limit"
    status=$?
    keep_coverage journeys || return 1
    [ $status -eq 0 ] || return $status
    # a journey this device can't drive is skipped, and says why: the step is partial, not a plain pass
    local skips
    skips="$(skipped_tests "$logs/results/denied" "$logs/results/journeys")"
    if [ "$skips" -gt 0 ]; then
        echo "$skips journey(s) skipped on this device (see the results in $logs/results)"
        return 77
    fi
    return 0
}

monkey_tests() {
    gradle :demo:app:connectedDebugAndroidTest "$(runner_arg package "$monkeys")" "$per_test_limit"
    local status=$?
    keep_coverage monkey || return 1
    return $status
}

step_device() { with_fake_hub device_tests; }
step_journey() { with_fake_hub journey_tests; }
# random input stays off the phone (F117): it can reach the system's quick settings and radios, so the monkey runs on the emulator
step_monkey() {
    case "${DEMO_DEVICE:?set DEMO_DEVICE to the adb serial of the device or emulator}" in
        emulator-*) with_fake_hub monkey_tests ;;
        *) echo "skipped on the phone: random input can reach the system UI (F117); run it with DEMO_DEVICE=emulator-5554"; return 77 ;;
    esac
}

step_coverage() {
    local last
    # beside the file the last run wrote, at whatever depth this AGP puts it
    last="$(find "$device_coverage" -name coverage.ec 2>/dev/null | head -1)"
    [ -n "$last" ] && [ -d "$kept" ] && cp "$kept"/*.ec "$(dirname "$last")" 2>/dev/null
    gradle :demo:app:createDebugUnitTestCoverageReport :demo:app:createDebugAndroidTestCoverageReport \
        -x :demo:app:testDebugUnitTest -x :demo:app:connectedDebugAndroidTest || return 1
    python3 "$root/demo/scripts/coverage.py" "$root/demo"
}

step_scripts() {
    local t
    for t in "$root"/demo/scripts/tests/*-test.sh; do bash "$t" || return 1; done
}

step_map() {
    # a device may lack what a journey needs (an emulator's photo picker; a phone that won't grant a test the
    # microphone, F150): the journey skips and says why, and the map reports the skip as a warning, not a failure
    : "${DEMO_DEVICE:?set DEMO_DEVICE to the adb serial of the device or emulator}"
    python3 "$root/demo/scripts/map_check.py" --allow-skipped
}

benchmarks="com.suhel.llamabro.demo.benchmark"
# PERF_CLASSES narrows a run to some classes (a partial run; the others are reported "NOT RUN")
benchmark_classes="${PERF_CLASSES:-StartupBenchmark ScrollBenchmark StreamingBenchmark SheetAndLayoutBenchmark}"
for _c in $benchmark_classes; do
    case " StartupBenchmark ScrollBenchmark StreamingBenchmark SheetAndLayoutBenchmark " in
        *" $_c "*) ;;
        *) echo "unknown benchmark class in PERF_CLASSES: $_c"; exit 2 ;;
    esac
done

# the phone's thermal status 2 or lower and its battery at 40 °C or less before a run, up to ten minutes: the SDK's
# device checks' cool (sdk/native/tests/cool.sh, tested by cool-test.sh; D260), in a subshell, since it exits on failure
wait_for_cool_phone() {
    (export ANDROID_SERIAL="$1" && source "$root/sdk/native/tests/cool.sh" && cool)
}

# Macrobenchmark refuses a phone whose clocks are not locked (UNLOCKED); only rooted phones can lock them, so the
# check is suppressed here and the budgets are written for an unlocked, cooled phone
step_perf() {
    local device="${DEMO_DEVICE:?set DEMO_DEVICE to the adb serial of the device or emulator}" out="$logs/perf" results_dir cls
    case "$device" in emulator-*) echo "the budgets are for the phone: unset DEMO_DEVICE"; return 1 ;; esac
    adb -s "$device" get-state >/dev/null 2>&1 || { echo "the device $device is not connected"; return 1; }
    export ANDROID_SERIAL="$device"
    rm -rf "$out"; mkdir -p "$out"
    for cls in $benchmark_classes; do
        wait_for_cool_phone "$device" || { echo "the phone stayed too hot for $cls"; return 1; }
        gradle :demo:benchmark:connectedBenchmarkReleaseAndroidTest \
            "$(runner_arg class "$benchmarks.$cls")" \
            -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=UNLOCKED || return 1
        results_dir="$root/demo/benchmark/build/outputs/connected_android_test_additional_output/benchmarkRelease/connected"
        cp "$results_dir"/*/*benchmarkData.json "$out/$cls.json" || return 1
        cp "$results_dir"/*/heap-alloc.json "$out/$cls-heap-alloc.json" 2>/dev/null
        cp "$results_dir"/*/*.perfetto-trace "$out/" 2>/dev/null
    done
    partial=()
    [ -n "${PERF_CLASSES:-}" ] && partial=(--classes "$(echo "$PERF_CLASSES" | tr ' ' ',')")
    python3 "$root/demo/scripts/perf.py" "$out"/*.json ${partial[@]+"${partial[@]}"} --report "$out/report.txt"
}

# the end-to-end journey with real models, on the phone: a debug build (its hub requests are logged, which the
# resume check reads) installed fresh, then eight steps; leave the phone alone while it runs
step_real() {
    local device="${DEMO_DEVICE:?set DEMO_DEVICE to the adb serial of the device or emulator}" out="$logs/real"
    case "$device" in emulator-*) echo "the real-model run is for the phone: unset DEMO_DEVICE"; return 1 ;; esac
    adb -s "$device" get-state >/dev/null 2>&1 || { echo "the device $device is not connected"; return 1; }
    adb -s "$device" shell dumpsys window | grep -q "isKeyguardShowing=false" || { echo "the phone is locked: unlock it and run again"; return 1; }
    radios_on "$device" || { echo "airplane mode is on: switch it off and run again"; return 1; }
    wait_for_cool_phone "$device" || { echo "the phone stayed too hot for the real-model run"; return 1; }
    rm -rf "$out"; mkdir -p "$out"
    python3 "$root/demo/scripts/e2e/real_model_e2e.py" --serial "$device" --out "$out" \
        --fresh "$root/demo/app/build/outputs/apk/debug/app-debug.apk"
}

# what the emulator needs, checked in seconds and all at once (D301)
if [ $device -eq 1 ] && [[ "${DEMO_DEVICE:-}" == emulator-* ]]; then
    "$root/sdk/scripts/ready.sh" --steps "${only:-device,journey}" --emulator "$DEMO_DEVICE" || exit 2
fi

run unit     gradle :demo:designsystem:verifyRoborazziDebug :demo:app:verifyRoborazziDebug
run lint     gradle :demo:app:lintDebug :demo:designsystem:lintDebug
run assemble gradle :demo:app:assembleDebug :demo:app:assembleRelease :demo:designsystem:assembleDebugAndroidTest :demo:app:assembleDebugAndroidTest
run ds       step_ds
# quality runs in a new Gradle process: a long-lived daemon can misread a module just changed (F209)
run quality  gradle --no-daemon qualityCheck
run scripts  step_scripts
# the steps that use the device, under its lock; map only reads their results, so it runs after the lock is let go
wants() { [ -z "$only" ] || [[ ",$only," == *",$1,"* ]]; }
wants_device=0
refused=0
if [ $device -eq 1 ]; then
    for s in device journey monkey coverage; do wants "$s" && wants_device=1; done
    [ $perf -eq 1 ] && wants perf && wants_device=1
    [ $real -eq 1 ] && wants real && wants_device=1
fi
# LeakCanary's heap dumps (tens of megabytes each) are not kept: they filled an emulator and failed a later install
clear_heap_dumps() {
    adb -s "${DEMO_DEVICE:-}" shell 'rm -rf /sdcard/Download/leakcanary-com.suhel.llamabro.demo*' > /dev/null 2>&1
}
# nothing of the demo is left running for the next session's pre-flight to find, and the lock goes, also on Ctrl-C
let_device_go() {
    local app
    for app in $demo_packages; do
        adb -s "${DEMO_DEVICE:-}" shell am force-stop "$app" > /dev/null 2>&1
    done
    # monkey ignores crashes, so it outlives a test process that crashed and would tap through whatever runs next; the
    # brackets keep the pattern from matching the shell that runs it
    adb -s "${DEMO_DEVICE:-}" shell "pkill -f '[c]om.android.commands.monkey'" > /dev/null 2>&1
    clear_heap_dumps
    rm -f "$device_lock"
}
if [ $wants_device -eq 1 ]; then
    # one session per device (F150): refuse if another uses it, else hold its lock until the device steps end
    printf '%-10s ' preflight
    # the device steps install the app under test and uninstall it when they end, also after a failed install: an
    # installed build they can't replace (another key, a higher version) would be deleted with its data, so it refuses
    if device_lock="$(ANDROID_SERIAL="${DEMO_DEVICE:-}" bash "$root/sdk/scripts/device-preflight.sh" $$ 2> "$logs/preflight.log")" &&
        gradle :demo:app:assembleDebug -q >> "$logs/preflight.log" 2>&1 &&
        ANDROID_SERIAL="${DEMO_DEVICE:-}" bash "$root/sdk/scripts/installed-guard.sh" com.suhel.llamabro.demo.debug \
            "$root/demo/app/build/outputs/apk/debug/app-debug.apk" 2>> "$logs/preflight.log"; then
        trap let_device_go EXIT
        clear_heap_dumps
        echo PASS; cat "$logs/preflight.log"
        run device step_device
        run journey step_journey
        run monkey step_monkey
        run coverage step_coverage
        [ $perf -eq 1 ] && run perf step_perf
        [ $real -eq 1 ] && run real step_real
        let_device_go
        trap - EXIT
    else
        rm -f "$device_lock"
        echo "FAIL: the device steps did not run"; sed 's/^/    /' "$logs/preflight.log"
        results+=("FAIL preflight"); failed=1; refused=1
    fi
fi
[ $device -eq 1 ] && [ $refused -eq 0 ] && run map step_map

echo
[ ${#results[@]} -gt 0 ] && printf '%s\n' ${results[@]+"${results[@]}"}
# a step named in --only that needs --device (or --perf, --real) without it runs nothing: that is not a pass
if [ ${#results[@]} -eq 0 ]; then echo "NO STEP RAN (a device step needs --device)"; exit 1; fi
if [ $failed -ne 0 ]; then echo "SOME CHECKS FAILED"; elif [ $skipped -ne 0 ]; then echo "PASS, WITH SKIPPED OR PARTIAL STEPS (see SKIP above)"; else echo "ALL PASS"; fi
exit $failed
