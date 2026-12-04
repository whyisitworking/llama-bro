#!/usr/bin/env bash
# Do not run again: five minutes of back-to-back load per mode overheated the phone (thermal status 4) on 2026-12-04.
# NPU polling at b12979 (F220): blocking (GGML_HEXAGON_OPPOLL=0), upstream's new default (unset: poll up to 50 ms, then
# block, ggml-hexagon.cpp:3738) and always polling (OPPOLL=1, what LlamaBroConfig.npuPolling sets). Per mode, a fresh
# upstream llama-server (the device tools in /data/local/tmp/lb-speech, the SDK's load flags) on HTP0 answers the
# benchmark's speed request (a 2,048-token document, "Summarise the document above.", 128 reply tokens, greedy) back to
# back for five minutes, after the phone's thermal status is 1 or lower, while research/ph/speech-output's
# thermal-sampler.sh records the NPU's temperature every second. Two rounds, the second in reverse order. Energy is not
# measured: the phone stays on its charger (the owner's choice, 2026-12-04; F156 has polling's energy on battery).
#
# usage: ab.sh SERIAL REMOTE_MODEL ROUNDS OUT_DIR   (one JSON line per request in OUT_DIR/requests.jsonl, one sampler CSV
#        per mode and round)
set -uo pipefail

serial="$1"; model="$2"; rounds="$3"; out="$4"
here="$(cd "$(dirname "$0")" && pwd)"
source_txt="$here/../../../sdk/llamabro-hexagon/src/androidTest/assets/source.txt"
remote=/data/local/tmp/lb-speech
port=18087
seconds=300
table=("block|GGML_HEXAGON_OPPOLL=0" "hybrid|" "poll|GGML_HEXAGON_OPPOLL=1")

a() { adb -s "$serial" "$@"; }
thermal() { a shell dumpsys thermalservice | sed -n 's/^Thermal Status: //p' | head -1 | tr -d '\r'; }
cool() {
    local t
    for _ in $(seq 1 90); do t="$(thermal)"; [ -n "$t" ] && [ "$t" -le 1 ] && return 0; sleep 10; done
    echo "the phone did not cool (thermal status $t)" >&2; return 1
}
wait_phone() {
    for _ in $(seq 1 60); do a get-state 2> /dev/null | grep -q device && return 0; sleep 5; done
    echo "the phone did not come back on adb" >&2; return 1
}
spid=""; tpid=""
stop() {
    [ -n "$spid" ] && kill "$spid" 2> /dev/null
    [ -n "$tpid" ] && kill "$tpid" 2> /dev/null
    a shell pkill -x llama-server 2> /dev/null; a shell pkill -f thermal-sampler 2> /dev/null
    wait 2> /dev/null; spid=""; tpid=""
}
mkdir -p "$out"
a push -q "$here/../speech-output/thermal-sampler.sh" /data/local/tmp/lb-thermal-sampler.sh > /dev/null
a forward tcp:$port tcp:$port > /dev/null
trap 'stop; a forward --remove tcp:'$port' 2> /dev/null; a shell rm -f /data/local/tmp/lb-thermal-sampler.sh' EXIT

for round in $(seq 1 "$rounds"); do
    order=("${table[@]}")
    [ $((round % 2)) -eq 0 ] && order=("${table[2]}" "${table[1]}" "${table[0]}")
    for row in "${order[@]}"; do
        name="${row%%|*}"; env="${row#*|}"
      # Wi-Fi adb can drop under load, which ends the server with its shell: an arm cut short is discarded whole and
      # run again once the phone is back, up to three tries
      for try in 1 2 3; do
        wait_phone || exit 1
        a forward tcp:$port tcp:$port > /dev/null
        cool || exit 1
        a shell "cd $remote && $env LD_LIBRARY_PATH=$remote/bin exec bin/llama-server -m $model -dev HTP0 -ngl 99 -c 8192 \
            -np 1 --cache-ram 1024 --ctx-checkpoints 8 -b 512 -ub 512 --load-mode none --fit off \
            --host 127.0.0.1 --port $port" > /dev/null 2>&1 < /dev/null &
        spid=$!
        ok=0
        for _ in $(seq 1 240); do curl -sf -m 2 "http://127.0.0.1:$port/health" > /dev/null && { ok=1; break; }; sleep 1; done
        [ $ok = 1 ] || { echo "$name r$round: the server never became healthy (try $try)"; stop; continue; }
        a shell sh /data/local/tmp/lb-thermal-sampler.sh > "$out/$name-r$round.csv" 2> /dev/null &
        tpid=$!
        python3 - "$source_txt" "$port" "$name" "$round" "$seconds" >> "$out/requests.jsonl" <<'PY'
import json, sys, time, urllib.request
src, port, name, rnd, seconds = sys.argv[1], sys.argv[2], sys.argv[3], int(sys.argv[4]), int(sys.argv[5])
def post(path, body):
    r = urllib.request.Request(f"http://127.0.0.1:{port}{path}", data=json.dumps(body).encode(),
                               headers={"Content-Type": "application/json"})
    return json.load(urllib.request.urlopen(r, timeout=900))
doc = post("/detokenize", {"tokens": post("/tokenize", {"content": open(src).read()})["tokens"][:2048]})["content"]
t0, i = time.time(), 0
while time.time() - t0 < seconds:
    t = post("/v1/chat/completions", {
        "messages": [{"role": "user", "content": doc + "\n\nSummarise the document above."}],
        "max_tokens": 128, "temperature": 0, "seed": 42, "cache_prompt": False,
        "chat_template_kwargs": {"enable_thinking": False}})["timings"]
    print(json.dumps({"mode": name, "round": rnd, "i": i, "at_s": round(time.time() - t0, 1),
                      "prompt_tps": round(t["prompt_per_second"], 1), "predicted_tps": round(t["predicted_per_second"], 2)}),
          flush=True)
    i += 1
PY
        status=$?
        stop; sleep 3
        if [ $status -eq 0 ]; then
            echo "$name r$round: $(grep -c "\"mode\": \"$name\", \"round\": $round" "$out/requests.jsonl") requests"
            break
        fi
        echo "$name r$round: cut short (try $try), discarded"
        grep -v "\"mode\": \"$name\", \"round\": $round," "$out/requests.jsonl" > "$out/requests.tmp"
        mv "$out/requests.tmp" "$out/requests.jsonl"
      done
    done
done
