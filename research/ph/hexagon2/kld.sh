#!/usr/bin/env bash
# Output quality on the NPU under Hexagon 2.0's defaults and upstream's higher-precision settings (F219), measured as
# llama.cpp measures quantisation quality: llama-perplexity saves the CPU's logits over a text once
# (--kl-divergence-base), then each NPU arm is scored against them (--kl-divergence): perplexity, the KL divergence
# from the CPU's distribution and how often the top token agrees. The text is the hexagon device test's source.txt (the
# build guide), 8 chunks of 512 tokens. The tool is llama-perplexity at the pinned build, built with
# LB_DEVICE_TOOLS_NAME=android-ppl-tools LB_EXTRA_TARGETS=llama-perplexity build-device-tools.sh and pushed to
# /data/local/tmp/lb-ppl with source.txt. Each arm waits for the phone's thermal status to be 1 or lower.
#
# usage: kld.sh SERIAL REMOTE_MODEL OUT_DIR
set -uo pipefail

serial="$1"; model="$2"; out="$3"
remote=/data/local/tmp/lb-ppl
common="-f $remote/source.txt -c 512 --chunks 8 -b 512"
table=(
    "new|"
    "fwht|GGML_HEXAGON_MM_FWHT=1"
    "mm2|GGML_HEXAGON_MM_SELECT=2"
    "oplower0|GGML_HEXAGON_OPLOWER=0"
    "old|GGML_HEXAGON_MM_SELECT=2 GGML_HEXAGON_OPLOWER=0"
)
a() { adb -s "$serial" "$@"; }
thermal() { a shell dumpsys thermalservice | sed -n 's/^Thermal Status: //p' | head -1 | tr -d '\r'; }
battery() { a shell dumpsys battery | sed -n 's/^ *temperature: //p' | head -1 | tr -d '\r'; }
# thermal status 1 or lower and the battery at 40 °C or less (D260)
cool() {
    local t b
    for _ in $(seq 1 120); do
        t="$(thermal)"; b="$(battery)"
        [ -n "$t" ] && [ "$t" -le 1 ] && [ -n "$b" ] && [ "$b" -le 400 ] && return 0
        sleep 10
    done
    echo "the phone did not cool (thermal status $t, battery ${b:-?} tenths of °C)" >&2; return 1
}
mkdir -p "$out"
base="$remote/cpu-logits.bin"
trap 'a shell rm -f "$base"' EXIT

cool || exit 1
a shell "cd $remote && LD_LIBRARY_PATH=$remote/bin bin/llama-perplexity -m $model --device none -ngl 0 $common \
    --kl-divergence-base $base" > "$out/cpu.log" 2>&1 < /dev/null
grep -E 'Final estimate' "$out/cpu.log" || { echo "the CPU base failed"; tail -5 "$out/cpu.log"; exit 1; }

for row in "${table[@]}"; do
    name="${row%%|*}"; env="${row#*|}"
    cool || exit 1
    a shell "cd $remote && $env LD_LIBRARY_PATH=$remote/bin bin/llama-perplexity -m $model -dev HTP0 -ngl 99 $common \
        --kl-divergence-base $base --kl-divergence" > "$out/$name.log" 2>&1 < /dev/null
    echo "== $name"
    grep -E 'Mean PPL|Mean    KLD|Mean KLD|Same top p|Maximum KLD|99.0%   KLD|KLD_99' "$out/$name.log" | head -6
done
