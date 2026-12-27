#!/usr/bin/env bash
# Runs stall-spike on the phone, one short burst: waits for thermal status 1 or lower and 40 °C or less, records the
# device's state before and after, and stops what it started after LIMIT_S.
# Usage: ANDROID_SERIAL=<serial> run.sh MODE TRIES FAULT LIMIT_MS
set -euo pipefail
: "${ANDROID_SERIAL:?set ANDROID_SERIAL}"
dir=/data/local/tmp/lb-stall
model="${MODEL:-/data/local/tmp/lb-contract-models/Qwen3.5-4B-Q4_K_M.gguf}"
state() {
    adb shell 'echo "battery $(dumpsys battery | sed -n "s/.*temperature: //p") thermal $(dumpsys thermalservice | sed -n "s/Thermal Status: //p" | head -1) caps $(cat /sys/devices/system/cpu/cpufreq/policy*/scaling_max_freq | tr "\n" " ")"'
}
for _ in $(seq 1 30); do
    s="$(state)"; echo "$s"
    read -r _ temp _ status _ <<< "$s"
    if [ "$temp" -le 400 ] && [ "$status" -le 1 ]; then break; fi
    sleep 60
done
rc=0
adb shell "cd $dir && LD_LIBRARY_PATH=$dir ADSP_LIBRARY_PATH=$dir SPIKE_LIBS=$dir timeout ${LIMIT_S:-240} ./stall-spike $model $*; echo exit \$?" || rc=$?
state
exit "$rc"
