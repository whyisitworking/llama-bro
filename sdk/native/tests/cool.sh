# Sourced by the device checks. cool waits for the phone's thermal status to reach 2 or lower and its battery to cool to
# LB_COOL_BATTERY tenths of a degree or less (default 400: 40 °C), reading both every LB_COOL_INTERVAL seconds (default
# 10) at most LB_COOL_TRIES times (default 60: ten minutes), and fails the check when they don't: a hot phone slows down,
# and a check run on one would fail its limits, or pass them by chance. The thermal status alone let a phone with a hot
# battery through, and speech then ran about 15% slower (F219, D260).
cool() {
    local s b _
    for _ in $(seq 1 "${LB_COOL_TRIES:-60}"); do
        s="$(adb shell dumpsys thermalservice | sed -n 's/^Thermal Status: //p' | tr -d '\r')"
        b="$(adb shell dumpsys battery | sed -n 's/^ *temperature: //p' | head -1 | tr -d '\r')"
        [ "${s:-0}" -le 2 ] && [ -n "$b" ] && [ "$b" -le "${LB_COOL_BATTERY:-400}" ] && return 0
        echo "thermal status $s, battery ${b:-unreadable} tenths of °C, waiting"; sleep "${LB_COOL_INTERVAL:-10}"
    done
    echo "FAIL: the phone didn't cool down"; exit 1
}
