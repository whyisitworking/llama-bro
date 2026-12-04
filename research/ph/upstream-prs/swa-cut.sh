#!/usr/bin/env bash
# Does upstream PR #31483's bug (llama_kv_cache_iswa::seq_rm reports success for a cut the sliding-window cache can no
# longer satisfy) reach llama-server, the path the SDK runs (F222)? On this machine, upstream llama-server at the pin
# with the SDK's load flags and Gemma 3 4B (sliding window 1,024): request A sends a 3,000-token document and a
# question; request B sends the document's first 1,500 tokens and another question, so the server must cut back to
# position 1,500, whose last 1,024 positions the window has overwritten. B's greedy reply must equal B's reply on a
# fresh server with no prompt cache. Three cut points are tried.
#
# usage: swa-cut.sh MODEL   (needs sdk/native/build/host from check.sh's build step)
set -uo pipefail
model="${1:?usage: swa-cut.sh MODEL}"
here="$(cd "$(dirname "$0")" && pwd)"
bin="$here/../../../sdk/native/build/host/bin/llama-server"
src="$here/../../../sdk/llamabro-hexagon/src/androidTest/assets/source.txt"
port=18741
pid=""
start() {
    "$bin" -m "$model" -c 8192 -np 1 --cache-ram 1024 --ctx-checkpoints 8 -b 512 -ub 512 --fit off \
        --host 127.0.0.1 --port $port > /dev/null 2>&1 < /dev/null &
    pid=$!
    for _ in $(seq 1 180); do curl -sf "http://127.0.0.1:$port/health" > /dev/null && return 0; sleep 1; done
    return 1
}
stop() { [ -n "$pid" ] && kill "$pid" 2> /dev/null; wait "$pid" 2> /dev/null; pid=""; }
trap stop EXIT

python_req() {  # python_req MODE CUT: MODE a = request A then B, b = B alone; prints B's reply
    python3 - "$src" "$port" "$1" "$2" <<'PY'
import json, sys, urllib.request
src, port, mode, cut = sys.argv[1], sys.argv[2], sys.argv[3], int(sys.argv[4])
def post(path, body):
    r = urllib.request.Request(f"http://127.0.0.1:{port}{path}", data=json.dumps(body).encode(),
                               headers={"Content-Type": "application/json"})
    return json.load(urllib.request.urlopen(r, timeout=900))
toks = post("/tokenize", {"content": open(src).read()})["tokens"]
doc_a = post("/detokenize", {"tokens": toks[:3000]})["content"]
doc_b = post("/detokenize", {"tokens": toks[:cut]})["content"]
def ask(doc, q, cache):
    return post("/completion", {"prompt": doc + "\n\nQuestion: " + q + "\nAnswer:", "n_predict": 48, "temperature": 0,
                                "cache_prompt": cache})["content"]
if mode == "a":
    ask(doc_a, "Which backends are described?", True)
    print(json.dumps(ask(doc_b, "What does the document say about CUDA?", True)))
else:
    print(json.dumps(ask(doc_b, "What does the document say about CUDA?", False)))
PY
}

fail=0
for cut in 1500 2000 2600; do
    start || { echo "server did not start"; exit 1; }
    cached="$(python_req a $cut)"; stop
    start || { echo "server did not start"; exit 1; }
    fresh="$(python_req b $cut)"; stop
    if [ "$cached" = "$fresh" ]; then echo "cut $cut: same reply"; else echo "cut $cut: DIFFERENT"; echo " cached $cached"; echo " fresh  $fresh"; fail=1; fi
done
exit $fail
