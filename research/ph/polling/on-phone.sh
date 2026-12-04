#!/system/bin/sh
# Runs on the phone, detached from adb (F220): Wi-Fi adb dropped every few minutes under load on 2026-12-04, and a
# dropped adb shell ends the server it started. For each polling mode and round, after the thermal status is 1 or
# lower: thermal-sampler.sh (research/ph/speech-output) records the temperatures every second, upstream llama-server
# (the device tools in /data/local/tmp/lb-speech, the SDK's load flags) loads Qwen3.5 4B Q4_K_M on HTP0, and curl posts
# request.json (the benchmark's speed request, made by run-on-phone.sh) back to back for five minutes. Rounds alternate
# the order. Everything lands in this script's folder; done.txt marks the end.
#
# usage (from run-on-phone.sh): sh on-phone.sh MODEL ROUNDS
dir=/data/local/tmp/lb-poll
model="$1"; rounds="$2"; port=18088; seconds=300
cd "$dir" || exit 1
rm -f done.txt responses.jsonl ./*.csv

status() { dumpsys thermalservice | sed -n 's/^Thermal Status: //p' | head -1; }
cool() {
    i=0
    while [ $i -lt 90 ]; do s=$(status); [ -n "$s" ] && [ "$s" -le 1 ] && return 0; sleep 10; i=$((i + 1)); done
    return 1
}

round=1
while [ $round -le "$rounds" ]; do
    if [ $((round % 2)) -eq 1 ]; then order="block hybrid poll"; else order="poll hybrid block"; fi
    for mode in $order; do
        case $mode in
            block) env="GGML_HEXAGON_OPPOLL=0" ;;
            hybrid) env="" ;;
            poll) env="GGML_HEXAGON_OPPOLL=1" ;;
        esac
        cool || { echo "$mode r$round: the phone did not cool" >> run.log; continue; }
        sh "$dir/thermal-sampler.sh" > "$dir/$mode-r$round.csv" 2> /dev/null &
        tpid=$!
        env $env LD_LIBRARY_PATH=/data/local/tmp/lb-speech/bin /data/local/tmp/lb-speech/bin/llama-server -m "$model" \
            -dev HTP0 -ngl 99 -c 8192 -np 1 --cache-ram 1024 --ctx-checkpoints 8 -b 512 -ub 512 --load-mode none \
            --fit off --host 127.0.0.1 --port $port > "$dir/server-$mode-r$round.log" 2>&1 &
        spid=$!
        i=0
        while [ $i -lt 240 ] && ! curl -sf "http://127.0.0.1:$port/health" > /dev/null; do sleep 1; i=$((i + 1)); done
        t0=$(date +%s); n=0
        while [ $(($(date +%s) - t0)) -lt $seconds ]; do
            r=$(curl -s -H 'Content-Type: application/json' --data @"$dir/request.json" \
                "http://127.0.0.1:$port/v1/chat/completions")
            case "$r" in
                *'"timings"'*) echo "{\"mode\": \"$mode\", \"round\": $round, \"i\": $n, \"at_s\": $(($(date +%s) - t0)), \"response\": $r}" \
                    >> responses.jsonl ;;
                *) echo "$mode r$round: request $n failed: $(echo "$r" | head -c 200)" >> run.log; sleep 2 ;;
            esac
            n=$((n + 1))
        done
        kill $spid $tpid 2> /dev/null
        wait $spid 2> /dev/null
        echo "$mode r$round: $n requests" >> run.log
        sleep 3
    done
    round=$((round + 1))
done
echo done > done.txt
