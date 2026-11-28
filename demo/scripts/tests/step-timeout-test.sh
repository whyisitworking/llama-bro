#!/usr/bin/env bash
# Exercises step-timeout.sh and check.sh's run() against a stub adb, with a step that hangs and a limit of 3 seconds: no
# phone needed. The hanging step has a child that holds the step open, as Gradle's does.
# usage: bash demo/scripts/tests/step-timeout-test.sh
here="$(cd "$(dirname "$0")" && pwd)"
S="$(mktemp -d)"; trap 'kill $(jobs -p) 2> /dev/null; rm -rf "$S"' EXIT
export PATH="$here/stub-bin:$PATH" STUB_LOG="$S/adb.log" DEMO_DEVICE=STUB1
fails=0
ok() { echo "ok   $1"; }
bad() { echo "FAIL $1"; fails=1; }

. "$here/../step-timeout.sh"

# limits: defaults, the two overrides, off
[ "$(step_limit_seconds device)" = 900 ] && ok "device default 15 min" || bad "device default"
[ -z "$(step_limit_seconds unit)" ] && ok "unit has no limit" || bad "unit limit"
[ "$(DEMO_STEP_TIMEOUT_MIN=2 step_limit_seconds monkey)" = 120 ] && ok "DEMO_STEP_TIMEOUT_MIN" || bad "all-steps override"
[ "$(DEMO_STEP_TIMEOUT_MIN=2 DEMO_STEP_TIMEOUT_MIN_MONKEY=5 step_limit_seconds monkey)" = 300 ] && ok "per-step override wins" || bad "per-step override"
[ -z "$(DEMO_STEP_TIMEOUT_MIN_JOURNEY=0 step_limit_seconds journey)" ] && ok "0 turns it off" || bad "off"

# run() from check.sh, with the steps replaced: cut check.sh at the first `run unit` line
# only and skipped are read by the run() cut out of check.sh below, which shellcheck cannot see
logs="$S/logs"; mkdir -p "$logs"; results=(); failed=0
# shellcheck disable=SC2034
only=""
# shellcheck disable=SC2034
skipped=0
eval "$(sed -n '/^demo_packages=/,/^gradle() /p' "$here/../check.sh" | sed '$d')"
step_journey() { sleep 600 & sleep 600; }   # a hang with a child
step_monkey() { echo quick; }
export DEMO_STEP_TIMEOUT_SEC=3
out="$(run journey step_journey 2>&1)"
echo "$out" | sed 's/^/       /'
case "$out" in *"FAIL ("*"timed out after 3 s; evidence in $logs/journey-timeout"*) ok "journey fails with the message" ;; *) bad "message" ;; esac
[ -s "$logs/journey-timeout/logcat.txt" ] && ok "logcat saved" || bad "logcat"
grep -q topResumedActivity "$logs/journey-timeout/top-activity.txt" && ok "top activity saved" || bad "top activity"
[ -n "$(ls "$logs/journey-timeout"/threads-* 2> /dev/null)" ] && ok "thread dump note saved" || bad "thread dump"
grep -q "am force-stop com.suhel.llamabro.demo.debug$" "$STUB_LOG" && ok "app force-stopped" || bad "force-stop"
grep -q "am force-stop com.suhel.llamabro.demo.debug.test$" "$STUB_LOG" && ok "test package force-stopped" || bad "force-stop test"
grep -q "reverse --remove tcp:18190" "$STUB_LOG" && ok "reverse removed" || bad "reverse"
grep -q "timed out after 3 s" "$logs/journey.log" && ok "message in the step's log" || bad "log message"
sleep 1
if pgrep -f "sleep 600" > /dev/null; then bad "a sleep 600 survived"; pkill -f "sleep 600"; else ok "the step's whole tree is gone"; fi

# the run goes on: the next step passes, and the failure is counted
out="$(run monkey step_monkey 2>&1)"
case "$out" in "monkey     PASS"*) ok "the next step runs" ;; *) bad "next step: $out" ;; esac
run journey step_journey > /dev/null 2>&1
[ "$failed" = 1 ] && [ "${results[0]}" = "FAIL journey" ] && ok "recorded as FAIL" || bad "result: $failed ${results[*]}"
# a step under its limit passes and leaves no watchdog behind
unset DEMO_STEP_TIMEOUT_SEC
run monkey step_monkey > /dev/null 2>&1
left="$(pgrep -fl "sleep 720")"; [ -z "$left" ] && ok "no watchdog left behind" || bad "watchdog left: $left"
echo; [ $fails = 0 ] && echo "STEP TIMEOUT TESTS PASS" || echo "STEP TIMEOUT TESTS FAILED"; exit $fails
