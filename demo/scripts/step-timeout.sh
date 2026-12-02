# shellcheck shell=bash
# Sourced by check.sh: a time limit for every step, so a stuck one fails instead of holding the gate for hours (a leaked
# model lease once blocked a journey's teardown for 3.5 hours). A device step also leaves evidence, and the device is
# cleaned up; a host step never touches a device, which another session may be using. Portable: macOS has no GNU
# timeout and bash 3.2, so the limit is a background watchdog with sleep and kill.
#
# The limit of a step is, first found: DEMO_STEP_TIMEOUT_SEC (seconds, for tests of this file), DEMO_STEP_TIMEOUT_MIN_<STEP>
# (minutes, STEP upper case: DEMO_STEP_TIMEOUT_MIN_JOURNEY), DEMO_STEP_TIMEOUT_MIN (minutes, every step), or the default
# below: about three times a device step's usual time, and for a host step enough for a first build in a new checkout
# and for Gradle's own limit on each module's tests (build.gradle.kts) to end a hung test first. 0 turns a limit off.
# A value that isn't a whole number stops check.sh before any step runs (step_limits_valid): a mistyped limit must not
# turn the limit off.

# step_limits_valid: whether every DEMO_STEP_TIMEOUT_* that is set is a whole number; names the first that isn't
step_limits_valid() {
    local var
    for var in "${!DEMO_STEP_TIMEOUT_@}"; do
        case "${!var}" in
            ''|*[!0-9]*) echo "$var must be a whole number, got: ${!var}" >&2; return 1 ;;
        esac
    done
}

# is_device_step NAME: whether the step uses the device, and check.sh holds its lock meanwhile
is_device_step() {
    case "$1" in device|journey|monkey|coverage|perf|real) return 0 ;; *) return 1 ;; esac
}

# step_limit_seconds NAME: the limit in seconds, empty when it is turned off
step_limit_seconds() {
    local name="$1" upper var min
    if [ -n "${DEMO_STEP_TIMEOUT_SEC:-}" ]; then echo "$DEMO_STEP_TIMEOUT_SEC"; return; fi
    case "$name" in
        device) min=15 ;;
        journey) min=12 ;;
        monkey) min=12 ;;
        coverage) min=15 ;;
        perf) min=180 ;;
        real) min=135 ;;
        *) min=30 ;;
    esac
    upper="$(echo "$name" | tr '[:lower:]' '[:upper:]')"
    var="DEMO_STEP_TIMEOUT_MIN_$upper"
    min="${!var:-${DEMO_STEP_TIMEOUT_MIN:-$min}}"
    case "$min" in ''|*[!0-9]*) echo "$var / DEMO_STEP_TIMEOUT_MIN must be whole minutes, got: $min" >&2; return 1 ;; esac
    [ "$min" -gt 0 ] && echo $((min * 60))
}

# step_limit_text SECONDS: "15 min", or "5 s" when it is not whole minutes
step_limit_text() {
    if [ $(($1 % 60)) -eq 0 ]; then echo "$(($1 / 60)) min"; else echo "$1 s"; fi
}

# descendants PID: every process below PID, deepest first
descendants() {
    local child
    for child in $(pgrep -P "$1" 2> /dev/null); do
        descendants "$child"
        echo "$child"
    done
}

# any_alive PID...: whether one of them still runs
any_alive() {
    local p
    for p in "$@"; do kill -0 "$p" 2> /dev/null && return 0; done
    return 1
}

# kill_tree PID: PID and everything below it, TERM first and KILL for what is still there two seconds later
kill_tree() {
    local all p
    all="$(descendants "$1") $1"
    # shellcheck disable=SC2086
    kill -TERM $all 2> /dev/null
    # shellcheck disable=SC2086
    for _ in $(seq 1 20); do any_alive $all || return 0; sleep 0.1; done
    for p in $all; do kill -0 "$p" 2> /dev/null && kill -KILL "$p" 2> /dev/null; done
    return 0
}

# find_jdb: the jdb of the JDK Gradle would use (JAVA_HOME, else java on the PATH), else of Android Studio's, else on the PATH
find_jdb() {
    local java home candidate
    if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/jdb" ]; then echo "$JAVA_HOME/bin/jdb"; return 0; fi
    java="$(command -v java 2> /dev/null)"
    if [ -n "$java" ]; then
        # resolve symlinks (macOS's /usr/bin/java is a stub, Linux's is a link) one level at a time
        while [ -L "$java" ]; do
            candidate="$(readlink "$java")"
            case "$candidate" in /*) java="$candidate" ;; *) java="$(dirname "$java")/$candidate" ;; esac
        done
        [ -x "$(dirname "$java")/jdb" ] && { echo "$(dirname "$java")/jdb"; return 0; }
    fi
    for home in "/Applications/Android Studio.app/Contents/jbr/Contents/Home" "/opt/android-studio/jbr"; do
        [ -x "$home/bin/jdb" ] && { echo "$home/bin/jdb"; return 0; }
    done
    command -v jdb 2> /dev/null
}

# free_port: a TCP port the OS picks
free_port() {
    python3 -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])'
}

# java_thread_dump SERIAL PID OUT: the app's Java threads, through jdb over JDWP (the device has no root, so debuggerd and
# kill -3 are out). Attaching makes the VM wait for no one: suspend stops the threads so that `where` can read them.
java_thread_dump() {
    local serial="$1" pid="$2" out="$3" jdb port jdb_pid
    jdb="$(find_jdb)"
    if [ -z "$jdb" ]; then echo "no thread dump: jdb not found (set JAVA_HOME to a JDK)" > "$out"; return 0; fi
    port="$(free_port)" || { echo "no thread dump: no free port" > "$out"; return 0; }
    if ! adb -s "$serial" forward "tcp:$port" "jdwp:$pid" > "$out" 2>&1; then
        echo "no thread dump: adb forward to jdwp:$pid failed (is the process debuggable?)" >> "$out"
        return 0
    fi
    printf 'suspend\nwhere all\nquit\n' |
        "$jdb" -connect "com.sun.jdi.SocketAttach:hostname=127.0.0.1,port=$port" > "$out" 2>&1 &
    jdb_pid=$!
    for _ in $(seq 1 30); do kill -0 "$jdb_pid" 2> /dev/null || break; sleep 1; done
    if kill -0 "$jdb_pid" 2> /dev/null; then
        kill_tree "$jdb_pid"; echo "(jdb did not finish in 30 s and was stopped)" >> "$out"
    fi
    adb -s "$serial" forward --remove "tcp:$port" > /dev/null 2>&1
    return 0
}

# timeout_evidence SERIAL DIR PACKAGE...: what the stuck run looked like, written into DIR before anything is killed
timeout_evidence() {
    local serial="$1" dir="$2" pkg pid; shift 2
    local seen=" "
    mkdir -p "$dir"
    adb -s "$serial" shell dumpsys activity activities 2>&1 | grep -E 'topResumedActivity|mResumedActivity|ResumedActivity' \
        > "$dir/top-activity.txt"
    [ -s "$dir/top-activity.txt" ] || echo "no resumed activity found (see logcat.txt)" > "$dir/top-activity.txt"
    adb -s "$serial" logcat -d > "$dir/logcat.txt" 2>&1
    for pkg in "$@"; do
        pid="$(adb -s "$serial" shell pidof "$pkg" 2> /dev/null | tr -d '\r' | awk '{print $1}')"
        [ -n "$pid" ] || continue
        # an instrumentation test runs in its app's process: one dump per process
        case "$seen" in *" $pid "*) continue ;; esac
        seen="$seen$pid "
        java_thread_dump "$serial" "$pid" "$dir/threads-$pkg-$pid.txt"
    done
    [ -n "$(find "$dir" -name 'threads-*' 2> /dev/null | head -1)" ] ||
        echo "no app process was running: no thread dump" > "$dir/threads-none.txt"
}

# timeout_cleanup SERIAL HUBLOG PACKAGE...: stop the apps and their instrumentation on the device, remove the adb reverses
# the fake hub set (18190 and its CDN port, from the hub's log) and every forward to this device
timeout_cleanup() {
    local serial="$1" hublog="$2" pkg ports fwd_serial local_port; shift 2
    for pkg in "$@"; do adb -s "$serial" shell am force-stop "$pkg" > /dev/null 2>&1; done
    adb -s "$serial" reverse --remove tcp:18190 > /dev/null 2>&1
    ports="$(head -1 "$hublog" 2> /dev/null |
        python3 -c 'import json,sys; p=json.loads(sys.stdin.read()); print(p["cdn"])' 2> /dev/null)"
    [ -z "$ports" ] || adb -s "$serial" reverse --remove "tcp:$ports" > /dev/null 2>&1
    # forwards are listed "SERIAL LOCAL REMOTE"; only this device's go
    adb forward --list 2> /dev/null | tr -d '\r' | while read -r fwd_serial local_port _; do
        [ "$fwd_serial" = "$serial" ] && adb -s "$serial" forward --remove "$local_port" > /dev/null 2>&1
    done
    return 0
}

# watchdog PID SECONDS FLAG SERIAL EVIDENCE_DIR HUBLOG PACKAGE...: after SECONDS, kill PID's tree; with a SERIAL (a device
# step), collect evidence first and clean up the device after. FLAG.fired exists from the moment the limit is hit, FLAG
# once everything is done.
watchdog() {
    local pid="$1" seconds="$2" flag="$3" serial="$4" dir="$5" hublog="$6"; shift 6
    sleep "$seconds"
    : > "$flag.fired"
    if [ -n "$serial" ]; then
        mkdir -p "$dir"
        {
            timeout_evidence "$serial" "$dir" "$@"
            kill_tree "$pid"
            timeout_cleanup "$serial" "$hublog" "$@"
        } > "$dir/watchdog.log" 2>&1
    else
        kill_tree "$pid"
    fi
    : > "$flag"
}
