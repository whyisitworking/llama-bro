#!/usr/bin/env bash
# How closely the NPU's greedy replies follow the CPU's under Hexagon 2.0's defaults and under the paths they replaced
# (F219). Per arm, a fresh upstream llama-server (the device tools in /data/local/tmp/lb-speech, the SDK's load flags)
# answers eight varied prompts, greedy, thinking off, at most 128 tokens each, after the phone's thermal status is 1 or
# lower. One JSON line per arm and prompt.
#
# usage: agree.sh SERIAL REMOTE_MODEL OUT.jsonl [ARMS]
#   ARMS: space-separated names from the table below (default: new old cpu). Each reply carries the chosen tokens and
#   their log-probabilities, so agree_summary.py can compare the arms token by token (F149's measure).
set -uo pipefail

serial="$1"; model="$2"; out="$3"; wanted="${4:-new old cpu}"
remote=/data/local/tmp/lb-speech
port=18085
table=(
    "new|"
    "old|GGML_HEXAGON_MM_SELECT=2 GGML_HEXAGON_OPLOWER=0"
    "mm2|GGML_HEXAGON_MM_SELECT=2"
    "oplower0|GGML_HEXAGON_OPLOWER=0"
    "cpu|CPU"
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
spid=""
stop() { [ -n "$spid" ] && kill "$spid" 2> /dev/null; a shell pkill -x llama-server 2> /dev/null; wait 2> /dev/null; spid=""; }
a forward tcp:$port tcp:$port > /dev/null
trap 'stop; a forward --remove tcp:'$port' 2> /dev/null' EXIT

for row in "${table[@]}"; do
    name="${row%%|*}"; env="${row#*|}"
    [[ " $wanted " == *" $name "* ]] || continue
    if [ "$env" = CPU ]; then dev="--device none -ngl 0"; env=""; else dev="-dev HTP0 -ngl 99"; fi
    cool || exit 1
    a shell "cd $remote && $env LD_LIBRARY_PATH=$remote/bin exec bin/llama-server -m $model $dev -c 8192 -np 1 \
        --cache-ram 1024 --ctx-checkpoints 8 -b 512 -ub 512 --load-mode none --fit off \
        --host 127.0.0.1 --port $port" > /dev/null 2>&1 < /dev/null &
    spid=$!
    ok=0
    for _ in $(seq 1 240); do curl -sf -m 2 "http://127.0.0.1:$port/health" > /dev/null && { ok=1; break; }; sleep 1; done
    [ $ok = 1 ] || { echo "$name: the server never became healthy"; stop; continue; }
    python3 - "$port" "$name" >> "$out" <<'PY'
import json, sys, urllib.request
port, name = sys.argv[1:]
prompts = [
    "Explain why the sky is blue to a ten-year-old.",
    "Write a Python function that returns the n-th Fibonacci number iteratively, with a docstring.",
    "What is 17 times 23? Show the working step by step.",
    "List five countries in South America and their capitals as a Markdown table.",
    "Translate into French: 'The train leaves at nine, so we should be at the station by half past eight.'",
    "Give a JSON object describing a book with the keys title, author, year and genres (an array).",
    "Write a haiku about the first snow of winter.",
    "Summarise the plot of Romeo and Juliet in three sentences.",
]
for i, p in enumerate(prompts):
    r = urllib.request.Request(f"http://127.0.0.1:{port}/v1/chat/completions", headers={"Content-Type": "application/json"},
        data=json.dumps({"messages": [{"role": "user", "content": p}], "max_tokens": 128, "temperature": 0,
                         "seed": 42, "cache_prompt": False, "chat_template_kwargs": {"enable_thinking": False},
                         "logprobs": True, "top_logprobs": 2}).encode())
    rep = json.load(urllib.request.urlopen(r, timeout=600))
    choice = rep["choices"][0]
    toks = [{"t": c["token"], "lp": c["logprob"],
             "alt": [[x["token"], x["logprob"]] for x in c.get("top_logprobs", [])]}
            for c in (choice.get("logprobs") or {}).get("content") or []]
    print(json.dumps({"arm": name, "prompt": i, "content": choice["message"]["content"], "tokens": toks}), flush=True)
PY
    echo "$name done"
    stop; sleep 3
done
