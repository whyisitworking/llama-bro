#!/usr/bin/env bash
# Does attention in the Adreno's on-chip memory (upstream #34784, GGML_OPENCL_FA_GMEM=1, off by default) make long
# chats faster on this phone? Upstream llama-server from an OpenCL build of the device tools (see
# ../gpu-drafting/abort.sh for the build line), Qwen3.5 4B Q4_K_M on `-dev GPUOpenCL -ngl 99` with the SDK's OpenCL
# setting (GGML_OPENCL_COOPK_DP4A=0, F75) and load flags. For each prompt length, off and on in the order off on on off,
# a fresh server each time, after thermal status 1 or lower and the battery at 40 °C or less. One short request warms
# the kernels, then one measured request: the prompt read cold, 64 tokens greedy. The speeds, the reply and the phone's
# state go to OUT.jsonl, the server's log beside it.
#
# usage: ab.sh SERIAL TOOLS_DIR OUT.jsonl [PROMPT_TOKENS...]   (default 1024 6144)
set -uo pipefail
serial="$1"; tools="$2"; out="$3"; shift 3
[ $# -gt 0 ] || set -- 1024 6144
here="$(cd "$(dirname "$0")" && pwd)"
remote=/data/local/tmp/lb-gmem
model="${LB_GMEM_MODEL:-/data/local/tmp/lb-spike/models/Qwen3.5-4B-Q4_K_M.gguf}"
port=18092
a() { adb -s "$serial" "$@"; }
thermal() { a shell dumpsys thermalservice | sed -n 's/^Thermal Status: //p' | head -1 | tr -d '\r'; }
battery() { a shell dumpsys battery | sed -n 's/^ *temperature: //p' | head -1 | tr -d '\r'; }
caps() { a shell 'cat /sys/devices/system/cpu/cpufreq/policy*/scaling_max_freq' | tr -d '\r' | paste -sd, -; }
cool() {
    local t b
    for _ in $(seq 1 120); do
        t="$(thermal)"; b="$(battery)"
        [ -n "$t" ] && [ "$t" -le 1 ] && [ -n "$b" ] && [ "$b" -le 400 ] && return 0
        sleep 10
    done
    echo "the phone did not cool (thermal status ${t:-?}, battery ${b:-?})" >&2; return 1
}
spid=""
stop() {
    [ -n "$spid" ] || return 0
    a shell "kill \$(cat $remote/pid) 2> /dev/null"; wait "$spid" 2> /dev/null; spid=""
}
a shell "rm -rf $remote && mkdir -p $remote/bin"
a push -q "$tools/." "$remote/bin/" > /dev/null
a forward tcp:$port tcp:$port > /dev/null
trap 'stop; a forward --remove tcp:'$port' 2> /dev/null; a shell rm -rf '$remote'' EXIT

round=0
for tokens in "$@"; do
    for on in 0 1 1 0; do
        round=$((round + 1)); log="$out.$tokens.$round.gmem$on.log"
        cool || exit 1
        state="$(thermal) $(battery) $(caps)"
        a shell "cd $remote && echo \$\$ > pid && GGML_OPENCL_FA_GMEM=$on GGML_OPENCL_COOPK_DP4A=0 \
            LD_LIBRARY_PATH=$remote/bin exec bin/llama-server -m $model -dev GPUOpenCL -ngl 99 -c 8192 -np 1 \
            --cache-ram 0 -b 512 -ub 512 --load-mode none --fit off --host 127.0.0.1 --port $port" > "$log" 2>&1 < /dev/null &
        spid=$!
        ok=0
        for _ in $(seq 1 240); do
            curl -sf -m 2 "http://127.0.0.1:$port/health" > /dev/null && { ok=1; break; }
            kill -0 "$spid" 2> /dev/null || break
            sleep 1
        done
        [ $ok = 1 ] || { echo "$tokens gmem=$on: the server never became healthy"; stop; continue; }
        python3 - "$port" "$tokens" "$on" "$state" "$here/../../../sdk/llamabro-hexagon/src/androidTest/assets/source.txt" "$out" <<'PY'
import json, sys, urllib.request
port, tokens, on, state, src, out = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]), sys.argv[4].split(), sys.argv[5], sys.argv[6]
def post(path, b):
    rq = urllib.request.Request(f"http://127.0.0.1:{port}{path}", data=json.dumps(b).encode(),
                                headers={"Content-Type": "application/json"})
    return json.load(urllib.request.urlopen(rq, timeout=600))
row = {"prompt_tokens": tokens, "gmem": on, "thermal": state[0], "battery": state[1], "caps": state[2]}
try:
    ids = post("/tokenize", {"content": open(src).read()})["tokens"]
    ids = (ids * (tokens // len(ids) + 1))[:tokens]
    post("/completion", {"prompt": ids[7:39], "n_predict": 4, "temperature": 0, "cache_prompt": False})
    r = post("/completion", {"prompt": ids, "n_predict": 64, "temperature": 0, "seed": 42, "ignore_eos": True,
                             "cache_prompt": False})
    t = r["timings"]
    row |= {"prompt_n": t["prompt_n"], "prompt_tps": round(t["prompt_per_second"], 1),
            "predicted_tps": round(t["predicted_per_second"], 2), "content": r["content"]}
except Exception as e:
    row["error"] = repr(e)[:300]
open(out, "a").write(json.dumps(row) + "\n")
print({k: v for k, v in row.items() if k != "content"}, flush=True)
PY
        stop; sleep 3
    done
done
