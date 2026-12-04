#!/usr/bin/env bash
# The CPU at b12653 against b12979 (F224): upstream llama-server from each build's device tools (b12653's built from
# main's sdk/native at 2e41c675 with its patches, b12979's from this branch), Qwen3.5 4B Q4_K_M on the CPU, the SDK's
# load flags, the benchmark's speed request (a 2,048-token document, "Summarise the document above.", 128 reply tokens,
# greedy). One request per build and round after thermal status 1 or lower and the battery at 40 °C or less; the order
# reverses in the second round.
#
# usage: cpu-ab.sh SERIAL OLD_TOOLS_DIR NEW_TOOLS_DIR ROUNDS OUT.jsonl
set -uo pipefail
serial="$1"; old="$2"; new="$3"; rounds="$4"; out="$5"
here="$(cd "$(dirname "$0")" && pwd)"
source_txt="$here/../../../sdk/llamabro-hexagon/src/androidTest/assets/source.txt"
model=/data/local/tmp/lb-spike/models/Qwen3.5-4B-Q4_K_M.gguf
port=18092
a() { adb -s "$serial" "$@"; }
thermal() { a shell dumpsys thermalservice | sed -n 's/^Thermal Status: //p' | head -1 | tr -d '\r'; }
battery() { a shell dumpsys battery | sed -n 's/^ *temperature: //p' | head -1 | tr -d '\r'; }
cool() {
    local t b
    for _ in $(seq 1 120); do
        t="$(thermal)"; b="$(battery)"
        [ -n "$t" ] && [ "$t" -le 1 ] && [ -n "$b" ] && [ "$b" -le 400 ] && return 0
        sleep 10
    done
    echo "the phone did not cool (thermal status $t, battery ${b:-?})" >&2; return 1
}
spid=""
stop() { [ -n "$spid" ] && kill "$spid" 2> /dev/null; a shell pkill -x llama-server 2> /dev/null; wait 2> /dev/null; spid=""; }
for b in b12653 b12979; do a shell "rm -rf /data/local/tmp/lb-cpu-$b && mkdir -p /data/local/tmp/lb-cpu-$b"; done
a push -q "$old/." /data/local/tmp/lb-cpu-b12653/ > /dev/null
a push -q "$new/." /data/local/tmp/lb-cpu-b12979/ > /dev/null
a forward tcp:$port tcp:$port > /dev/null
trap 'stop; a forward --remove tcp:'$port' 2> /dev/null; a shell rm -rf /data/local/tmp/lb-cpu-b12653 /data/local/tmp/lb-cpu-b12979' EXIT
for round in $(seq 1 "$rounds"); do
    order="b12653 b12979"; [ $((round % 2)) -eq 0 ] && order="b12979 b12653"
    for b in $order; do
        cool || exit 1
        d=/data/local/tmp/lb-cpu-$b
        a shell "cd $d && LD_LIBRARY_PATH=$d exec ./llama-server -m $model --device none -ngl 0 -c 8192 -np 1 --cache-ram 1024 \
            --ctx-checkpoints 8 -b 512 -ub 512 --load-mode none --fit off --host 127.0.0.1 --port $port" > /dev/null 2>&1 < /dev/null &
        spid=$!
        for _ in $(seq 1 240); do curl -sf -m 2 "http://127.0.0.1:$port/health" > /dev/null && break; sleep 1; done
        python3 - "$source_txt" "$port" "$b" "$round" >> "$out" <<'PY'
import json, sys, urllib.request
src, port, build, rnd = sys.argv[1], sys.argv[2], sys.argv[3], int(sys.argv[4])
def post(path, body):
    r = urllib.request.Request(f"http://127.0.0.1:{port}{path}", data=json.dumps(body).encode(),
                               headers={"Content-Type": "application/json"})
    return json.load(urllib.request.urlopen(r, timeout=900))
doc = post("/detokenize", {"tokens": post("/tokenize", {"content": open(src).read()})["tokens"][:2048]})["content"]
t = post("/v1/chat/completions", {"messages": [{"role": "user", "content": doc + "\n\nSummarise the document above."}],
         "max_tokens": 128, "temperature": 0, "seed": 42, "cache_prompt": False,
         "chat_template_kwargs": {"enable_thinking": False}})["timings"]
print(json.dumps({"build": build, "round": rnd, "prompt_tps": round(t["prompt_per_second"], 1),
                  "predicted_tps": round(t["predicted_per_second"], 2)}))
PY
        tail -1 "$out"
        stop; sleep 3
    done
done
