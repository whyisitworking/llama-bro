#!/usr/bin/env bash
# Starts on-phone.sh detached on the phone, waits for it (riding out Wi-Fi adb drops), and pulls its files into
# OUT_DIR as polling/summary.py reads them: requests.jsonl (one line per request with the server's timings) and one
# sampler CSV per mode and round (F220).
#
# usage: run-on-phone.sh SERIAL REMOTE_MODEL ROUNDS OUT_DIR
set -uo pipefail
serial="$1"; model="$2"; rounds="$3"; out="$4"
here="$(cd "$(dirname "$0")" && pwd)"
dir=/data/local/tmp/lb-poll
a() { adb -s "$serial" "$@"; }
wait_phone() { for _ in $(seq 1 120); do a get-state 2> /dev/null | grep -q device && return 0; sleep 5; done; return 1; }

wait_phone || { echo "no phone"; exit 1; }
a shell "pkill -x llama-server; rm -rf $dir && mkdir -p $dir"
a push -q "$here/on-phone.sh" "$here/request.json" "$here/../speech-output/thermal-sampler.sh" "$dir/" > /dev/null
a shell "cd $dir && setsid sh on-phone.sh $model $rounds > run.log 2>&1 < /dev/null &"
echo "started on the phone at $(date +%H:%M)"
seen=0
while true; do
    sleep 30
    wait_phone || { echo "the phone did not come back on adb"; exit 1; }
    lines="$(a shell "cat $dir/run.log 2> /dev/null")"
    n="$(printf '%s\n' "$lines" | grep -c 'requests\|did not' || true)"
    if [ "$n" -gt "$seen" ]; then printf '%s\n' "$lines" | grep 'requests\|did not' | tail -n +$((seen + 1)); seen=$n; fi
    a shell "[ -f $dir/done.txt ]" 2> /dev/null && break
done
mkdir -p "$out"
a pull -q "$dir/." "$out/" > /dev/null
python3 - "$out" <<'PY'
import json, sys
from pathlib import Path
out = Path(sys.argv[1])
with open(out / "requests.jsonl", "w") as f:
    for line in (out / "responses.jsonl").read_text().splitlines():
        r = json.loads(line)
        t = r["response"]["timings"]
        f.write(json.dumps({"mode": r["mode"], "round": r["round"], "i": r["i"], "at_s": r["at_s"],
                            "prompt_tps": round(t["prompt_per_second"], 1),
                            "predicted_tps": round(t["predicted_per_second"], 2)}) + "\n")
PY
a shell "pkill -x llama-server; rm -rf $dir"
echo "done at $(date +%H:%M)"
