#!/usr/bin/env bash
# Does drafting still abort ggml-opencl at the pin (F125 at b12352; F222)? Upstream llama-server from an OpenCL build
# of the device tools (build-device-tools.sh with LB_DEVICE_TOOLS_NAME=android-gpu-tools
# LB_EXTRA_CMAKE_ARGS='"-DLB_BACKENDS=hexagon;opencl"' LB_EXTRA_TARGETS=ggml-opencl), Qwen3.5 4B Q4_K_M on
# `-dev GPUOpenCL -ngl 99` with the SDK's OpenCL setting (GGML_OPENCL_COOPK_DP4A=0, F75) and load flags. Per case one
# request after the phone's thermal status is 1 or lower and its battery 40 °C or less: plain, MTP (draft max 4), DFlash
# (its Q8_0 draft) and n-gram (upstream's ngram-mod values, on a reply that repeats the prompt so it drafts). A case
# passes when the server answers and is still alive; the reply, the drafted and accepted counts and the speeds go to
# OUT.jsonl, the server's log beside it.
#
# usage: abort.sh SERIAL TOOLS_DIR OUT.jsonl [summary|json]   (json: every case gets F67's kind of JSON extraction
#        request, n-gram included, to compare speeds where drafting usually wins)
set -uo pipefail
serial="$1"; tools="$2"; out="$3"; kind="${4:-summary}"
here="$(cd "$(dirname "$0")" && pwd)"
remote=/data/local/tmp/lb-gpu
model=/data/local/tmp/lb-spike/models/Qwen3.5-4B-Q4_K_M.gguf
draft=/sdcard/Android/data/com.suhel.llamabro.hexagon.test/files/Qwen3.5-4B-DFlash-Q8_0.gguf
port=18091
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
a shell "rm -rf $remote && mkdir -p $remote/bin"
a push -q "$tools/." "$remote/bin/" > /dev/null
a forward tcp:$port tcp:$port > /dev/null
trap 'stop; a forward --remove tcp:'$port' 2> /dev/null; a shell rm -rf '$remote'' EXIT

cases=(
    "plain|"
    "mtp|--spec-type draft-mtp --spec-draft-n-max 4"
    "dflash|-md $draft --spec-type draft-dflash --spec-draft-n-max 15 --flash-attn on"
    "ngram|--spec-type ngram-mod --spec-ngram-mod-n-match 24 --spec-ngram-mod-n-min 48 --spec-ngram-mod-n-max 64"
)
for row in "${cases[@]}"; do
    name="${row%%|*}"; extra="${row#*|}"
    cool || exit 1
    a shell "cd $remote && GGML_OPENCL_COOPK_DP4A=0 LD_LIBRARY_PATH=$remote/bin exec bin/llama-server -m $model \
        -dev GPUOpenCL -ngl 99 -c 8192 -np 1 --cache-ram 1024 --ctx-checkpoints 8 -b 512 -ub 512 --load-mode none \
        --fit off $extra --host 127.0.0.1 --port $port" > "$out.$name.log" 2>&1 < /dev/null &
    spid=$!
    ok=0
    for _ in $(seq 1 240); do curl -sf -m 2 "http://127.0.0.1:$port/health" > /dev/null && { ok=1; break; }; sleep 1; done
    if [ $ok = 0 ]; then echo "$name: the server never became healthy"; stop; continue; fi
    python3 - "$port" "$name" "$here/../../../sdk/llamabro-hexagon/src/androidTest/assets/source.txt" "$kind" >> "$out" <<'PY'
import json, sys, urllib.request, urllib.error
port, name, src, kind = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4]
text = open(src).read()[:3000]
def post(path, b):
    rq = urllib.request.Request(f"http://127.0.0.1:{port}{path}", data=json.dumps(b).encode(),
                                headers={"Content-Type": "application/json"})
    return json.load(urllib.request.urlopen(rq, timeout=600))
if kind == "json":
    # DflashDeviceTest's request: the guide's first 2,048 tokens, then the instruction
    doc = post("/detokenize", {"tokens": post("/tokenize", {"content": open(src).read()})["tokens"][:2048]})["content"]
    text = doc
prompt = (text + "\n\nList every backend the document above describes as a JSON array of objects with the keys "
          "\"name\", \"cmake_flag\" and \"platforms\" (an array of strings). Output only the JSON.") if kind == "json" else ("Copy the following text exactly, word for word, without any comment:\n\n" + text) if name == "ngram" else \
    ("Summarise this in five bullet points:\n\n" + text)
body = {"messages": [{"role": "user", "content": prompt}], "max_tokens": 256, "temperature": 0, "seed": 42,
        "cache_prompt": False, "chat_template_kwargs": {"enable_thinking": False}}
try:
    r = urllib.request.Request(f"http://127.0.0.1:{port}/v1/chat/completions", data=json.dumps(body).encode(),
                               headers={"Content-Type": "application/json"})
    rep = json.load(urllib.request.urlopen(r, timeout=600))
    t = rep["timings"]
    print(json.dumps({"case": name, "kind": kind, "answered": True, "draft_n": t.get("draft_n"), "draft_n_accepted": t.get("draft_n_accepted"),
                      "prompt_tps": round(t["prompt_per_second"], 1), "predicted_tps": round(t["predicted_per_second"], 2),
                      "content": rep["choices"][0]["message"]["content"]}))
except Exception as e:
    print(json.dumps({"case": name, "answered": False, "error": repr(e)[:300]}))
PY
    alive=$(a shell pidof llama-server | tr -d '\r')
    tail -1 "$out" | python3 -c 'import json,sys;j=json.load(sys.stdin);print(j["case"],"answered" if j["answered"] else "FAILED",j.get("draft_n"),j.get("draft_n_accepted"),j.get("predicted_tps"),j.get("error",""))'
    echo "$name: server ${alive:+alive}${alive:-gone}; $(grep -c -E 'CL_INVALID|error -54|GGML_ASSERT|abort' "$out.$name.log") abort lines"
    stop; sleep 3
done
