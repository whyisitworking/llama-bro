#!/usr/bin/env bash
# Exercises the device checks' cool (sdk/native/tests/cool.sh) against a stub adb: a phone that cools goes on, one that
# stays hot fails the check. No phone needed.
# usage: bash sdk/scripts/tests/cool-test.sh
here="$(cd "$(dirname "$0")" && pwd)"
export PATH="$here/stub-adb:$PATH" ANDROID_SERIAL=PHONE1 LB_COOL_TRIES=2 LB_COOL_INTERVAL=0
fails=0
expect() {  # expect 0|1 NAME THERMAL [BATTERY]
    local want="$1" name="$2"
    (export STUB_THERMAL="$3" STUB_BATTERY="${4:-300}" && source "$here/../../native/tests/cool.sh" && cool && echo "went on") > /dev/null; local got=$?
    if [ "$got" = "$want" ]; then echo "ok   $name"; else echo "FAIL $name (exit $got, want $want)"; fails=1; fi
}
expect 0 "a cool phone" 1
expect 0 "a phone at status 2" 2
expect 1 "a phone that stays hot" 3
expect 0 "a battery at 40 °C" 0 400
expect 1 "a battery that stays hot" 0 470
exit $fails
