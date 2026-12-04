#!/usr/bin/env bash
# Hexagon 2.0's run-time defaults against the paths they replaced, on the phone's NPU (F219). Upstream llama-server
# from the device tools (sdk/native/tests/device-speech/run.sh pushes them to /data/local/tmp/lb-speech), the SDK's load
# flags, one arm per fresh server: each arm sets its environment, loads the model on HTP0 (or the CPU, for the
# reference), waits for the phone's thermal status to be 1 or lower, and sends the benchmark's speed request
# (research/bench/README.md): a document of 2,048 tokens and "Summarise the document above.", at most 128 reply tokens,
# greedy, thinking off, no prompt cache. The arm order reverses in every second round. One JSON line per arm and round.
#
# usage: ab.sh SERIAL REMOTE_MODEL ROUNDS OUT.jsonl [ARMS]
#   mtp: MTP drafting with the SDK's flags (sdk/native/bridge/src/config.cpp, draft max 3), for the upgrade's step 4 (F221)
#   ARMS: space-separated names from the table below (default: all of them)
set -uo pipefail

serial="$1"; model="$2"; rounds="$3"; out="$4"
here="$(cd "$(dirname "$0")" && pwd)"
source_txt="$here/../../../sdk/llamabro-hexagon/src/androidTest/assets/source.txt"
remote=/data/local/tmp/lb-speech
port=18083

# name|environment|extra flags
table=(
    "default||"
    "mm2|GGML_HEXAGON_MM_SELECT=2|"
    "oplower0|GGML_HEXAGON_OPLOWER=0|"
    "fwht|GGML_HEXAGON_MM_FWHT=1|"
    "mtp||--spec-type draft-mtp --spec-draft-n-max 3"
    "default-q8kv||-ctk q8_0 -ctv q8_0 -fa on"
    "fa2-q8kv|GGML_HEXAGON_FA_SELECT=2|-ctk q8_0 -ctv q8_0 -fa on"
    "cpu||CPU"
)
wanted="${5:-default mm2 oplower0 default-q8kv fa2-q8kv cpu}"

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

spid=""
stop() {
    [ -n "$spid" ] && kill "$spid" 2> /dev/null
    a shell pkill -x llama-server 2> /dev/null
    wait 2> /dev/null; spid=""
}
a forward tcp:$port tcp:$port > /dev/null
trap 'stop; a forward --remove tcp:'$port' 2> /dev/null' EXIT

arms=()
for row in "${table[@]}"; do
    name="${row%%|*}"
    [[ " $wanted " == *" $name "* ]] && arms+=("$row")
done

for round in $(seq 1 "$rounds"); do
    order=("${arms[@]}")
    if [ $((round % 2)) -eq 0 ]; then
        order=(); for ((i = ${#arms[@]} - 1; i >= 0; i--)); do order+=("${arms[$i]}"); done
    fi
    for row in "${order[@]}"; do
        name="${row%%|*}"; rest="${row#*|}"; env="${rest%%|*}"; extra="${rest#*|}"
        if [ "$extra" = CPU ]; then dev="--device none -ngl 0"; extra=""; else dev="-dev HTP0 -ngl 99"; fi
        cool || exit 1
        status="$(thermal)"
        t0=$(date +%s)
        a shell "cd $remote && $env LD_LIBRARY_PATH=$remote/bin exec bin/llama-server -m $model $dev -c 8192 -np 1 \
            --cache-ram 1024 --ctx-checkpoints 8 -b 512 -ub 512 --load-mode none --fit off $extra \
            --host 127.0.0.1 --port $port" > /dev/null 2>&1 < /dev/null &
        spid=$!
        ok=0
        for _ in $(seq 1 240); do curl -sf -m 2 "http://127.0.0.1:$port/health" > /dev/null && { ok=1; break; }; sleep 1; done
        load_s=$(($(date +%s) - t0))
        if [ $ok = 1 ]; then
            python3 - "$source_txt" "$port" "$name" "$round" "$status" "$load_s" "$env" "$extra" >> "$out" <<'PY'
import json, sys, urllib.request
src, port, name, rnd, status, load_s, env, extra = sys.argv[1:]
def post(path, body):
    r = urllib.request.Request(f"http://127.0.0.1:{port}{path}", data=json.dumps(body).encode(),
                               headers={"Content-Type": "application/json"})
    return json.load(urllib.request.urlopen(r, timeout=900))
doc = post("/detokenize", {"tokens": post("/tokenize", {"content": open(src).read()})["tokens"][:2048]})["content"]
rep = post("/v1/chat/completions", {
    "messages": [{"role": "user", "content": doc + "\n\nSummarise the document above."}],
    "max_tokens": 128, "temperature": 0, "seed": 42, "cache_prompt": False,
    "chat_template_kwargs": {"enable_thinking": False}})
t = rep["timings"]
print(json.dumps({"arm": name, "round": int(rnd), "thermal_before": int(status), "load_s": int(load_s), "env": env,
                  "flags": extra, "prompt_n": t["prompt_n"], "prompt_tps": round(t["prompt_per_second"], 1),
                  "predicted_n": t["predicted_n"], "predicted_tps": round(t["predicted_per_second"], 2),
                  "content": rep["choices"][0]["message"]["content"]}))
PY
            tail -1 "$out" | python3 -c 'import json,sys;j=json.load(sys.stdin);print(j["round"],j["arm"],"prompt",j["prompt_tps"],"t/s reply",j["predicted_tps"],"t/s load",j["load_s"],"s")'
        else
            echo "{\"arm\": \"$name\", \"round\": $round, \"ok\": false}" >> "$out"
            echo "$round $name: the server never became healthy"
        fi
        stop; sleep 3
    done
done
