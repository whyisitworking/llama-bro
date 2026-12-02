# Sourced by the device checks. cool waits for the phone's thermal status to reach 2 or lower, reading it every
# LB_COOL_INTERVAL seconds (default 10) at most LB_COOL_TRIES times (default 60: ten minutes), and fails the check when
# it doesn't: a hot phone slows down, and a check run on one would fail its limits, or pass them by chance.
cool() {
    local s _
    for _ in $(seq 1 "${LB_COOL_TRIES:-60}"); do
        s="$(adb shell dumpsys thermalservice | sed -n 's/^Thermal Status: //p' | tr -d '\r')"
        [ "${s:-0}" -le 2 ] && return 0
        echo "thermal status $s, waiting"; sleep "${LB_COOL_INTERVAL:-10}"
    done
    echo "FAIL: the phone didn't cool down"; exit 1
}
