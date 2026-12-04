#!/usr/bin/env bash
# Does upstream PR #30722's bug reach typed output on a real Gemma 4 (F223)? The SDK's typed output with Think off sends
# a JSON schema as response_format and enable_thinking false (sdk/llamabro/.../internal/ChatJson.kt, chat/Reasoning.kt).
# On this machine, on the CPU (--device none), the same eight requests go to two llama-server builds: SERVER_A without
# the PR (the SDK's host build) and SERVER_B with it (upstream b12979 plus the PR). Per reply: the finish reason, any
# reasoning or thought-channel text, the completion tokens, and whether the content parses as JSON with the schema's
# required keys. One JSON line per server and request.
#
# usage: gemma4-schema.sh MODEL SERVER_A SERVER_B OUT.jsonl
set -uo pipefail
model="$1"; a_bin="$2"; b_bin="$3"; out="$4"
port=18742
pid=""
stop() { [ -n "$pid" ] && kill "$pid" 2> /dev/null; wait "$pid" 2> /dev/null; pid=""; }
trap stop EXIT
for arm in "without-pr|$a_bin" "with-pr|$b_bin"; do
    name="${arm%%|*}"; bin="${arm#*|}"
    "$bin" -m "$model" --device none -c 8192 -np 1 --host 127.0.0.1 --port $port > "$out.$name.log" 2>&1 < /dev/null &
    pid=$!
    for _ in $(seq 1 180); do curl -sf "http://127.0.0.1:$port/health" > /dev/null && break; sleep 1; done
    python3 - "$port" "$name" >> "$out" <<'PY'
import json, sys, urllib.request
port, name = sys.argv[1], sys.argv[2]
schema = {"type": "object", "properties": {"answer": {"type": "string"}, "confidence": {"type": "number"},
          "reasons": {"type": "array", "items": {"type": "string"}}}, "required": ["answer", "confidence", "reasons"]}
prompts = [
    "Is a tomato a fruit or a vegetable?",
    "Which is larger, 9.11 or 9.9? Think it through.",
    "Plan a three-day trip to Kyoto.",
    "What causes the seasons on Earth?",
    "A bat and a ball cost 1.10 in total. The bat costs 1.00 more than the ball. How much is the ball?",
    "Should a small team write its own database? Consider the trade-offs carefully.",
    "Translate 'good morning' into Japanese and explain the politeness level.",
    "How many r's are in the word strawberry?",
]
for i, p in enumerate(prompts):
    body = {"messages": [{"role": "user", "content": p}], "max_tokens": 512, "temperature": 0, "seed": 42,
            "response_format": {"type": "json_schema", "json_schema": {"name": "reply", "schema": schema}},
            "chat_template_kwargs": {"enable_thinking": False}}
    r = urllib.request.Request(f"http://127.0.0.1:{port}/v1/chat/completions", data=json.dumps(body).encode(),
                               headers={"Content-Type": "application/json"})
    rep = json.load(urllib.request.urlopen(r, timeout=900))
    c = rep["choices"][0]; m = c["message"]; content = m.get("content") or ""
    try:
        j = json.loads(content); ok = all(k in j for k in schema["required"])
    except Exception:
        ok = False
    print(json.dumps({"server": name, "prompt": i, "finish": c["finish_reason"],
                      "reasoning_chars": len(m.get("reasoning_content") or ""),
                      "thought_in_content": "<|channel>thought" in content or "thought" in content[:40],
                      "completion_tokens": rep["usage"]["completion_tokens"], "valid_json": ok,
                      "content": content[:300], "reasoning": (m.get("reasoning_content") or "")[:300]}), flush=True)
PY
    stop
done
