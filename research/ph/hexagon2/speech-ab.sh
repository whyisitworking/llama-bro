#!/usr/bin/env bash
# Speech on the NPU under Hexagon 2.0's defaults and the paths they replaced (F219): device-speech's request
# (sdk/native/tests/device-speech/run.sh: LFM3-Omni-2B Q4_K_M with its Q8_0 projector on HTP0, polling on, the same
# 55-word text, voice and seed) per arm, a fresh server each, after the phone's thermal status is 1 or lower, the arm
# order reversed in every second round. Needs the device tools already in /data/local/tmp/lb-speech (device-speech
# pushes them). One JSON line per arm and round.
#
# usage: speech-ab.sh SERIAL ROUNDS OUT.jsonl [ARMS]
#   ARMS: space-separated names from the table below (default: default mm2 oplower0). With LB_HEX_VERBOSE=1 each
#   server's log, with the backend's verbose lines (GGML_HEXAGON_VERBOSE=1), is kept beside OUT as
#   <OUT>.<arm>.r<round>.log.
set -uo pipefail

serial="$1"; rounds="$2"; out="$3"; wanted="${4:-default mm2 oplower0}"
verbose="${LB_HEX_VERBOSE:-0}"
models=/data/local/tmp/lb-spike/models
remote=/data/local/tmp/lb-speech
port=18084
work="$(mktemp -d)"
# polling is part of each arm: device-speech polls always (OPPOLL=1, as npuPolling), "hybrid" leaves upstream's default
table=(
    "default|GGML_HEXAGON_OPPOLL=1"
    "mm2|GGML_HEXAGON_MM_SELECT=2 GGML_HEXAGON_OPPOLL=1"
    "oplower0|GGML_HEXAGON_OPLOWER=0 GGML_HEXAGON_OPPOLL=1"
    "fwht|GGML_HEXAGON_MM_FWHT=1 GGML_HEXAGON_OPPOLL=1"
    "hybrid|"
    "block|GGML_HEXAGON_OPPOLL=0"
)
text="Tomorrow will be warmer, around eighteen degrees, and the sun should come out by the afternoon. If you are planning a trip to the museum, go early, because the queues grow quickly after ten o'clock. Bring an umbrella, a light jacket, and a bottle of water, and remember that most shops close early on Sunday."
body=$(python3 -c "import json,sys; print(json.dumps({'input':sys.argv[1],'voice':'female','seed':42}))" "$text")

a() { adb -s "$serial" "$@"; }
thermal() { a shell dumpsys thermalservice | sed -n 's/^Thermal Status: //p' | head -1 | tr -d '\r'; }
battery() { a shell dumpsys battery | sed -n 's/^ *temperature: //p' | head -1 | tr -d '\r'; }
# thermal status 1 or lower and the battery at 40 °C or less (the phone overheated under sustained load, 2026-12-04)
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
trap 'stop; a forward --remove tcp:'$port' 2> /dev/null; rm -rf "$work"' EXIT

for round in $(seq 1 "$rounds"); do
    order=("${table[@]}")
    if [ $((round % 2)) -eq 0 ]; then
        order=(); for ((i = ${#table[@]} - 1; i >= 0; i--)); do order+=("${table[$i]}"); done
    fi
    for row in "${order[@]}"; do
        name="${row%%|*}"; env="${row#*|}"
        [[ " $wanted " == *" $name "* ]] || continue
        log=/dev/null
        if [ "$verbose" = 1 ]; then env="$env GGML_HEXAGON_VERBOSE=1"; log="$out.$name.r$round.log"; fi
        cool || exit 1
        status="$(thermal)"
        a shell "cd $remote && $env LD_LIBRARY_PATH=$remote/bin exec bin/llama-server \
            -m $models/LFM3-Omni-2B-Q4_K_M.gguf --mmproj $models/mmproj-LFM3-Omni-2B-Q8_0.gguf -c 4096 -np 1 --fit off \
            -dev HTP0 -ngl 99 --host 127.0.0.1 --port $port" > "$log" 2>&1 < /dev/null &
        spid=$!
        ok=0
        for _ in $(seq 1 180); do curl -sf -m 2 "http://127.0.0.1:$port/health" > /dev/null && { ok=1; break; }; sleep 1; done
        if [ $ok = 1 ]; then
            read -r code took < <(curl -s -o "$work/speech.wav" -w '%{http_code} %{time_total}\n' \
                -H 'Content-Type: application/json' -d "$body" "http://127.0.0.1:$port/tts")
            python3 - "$work/speech.wav" "$took" "$code" "$name" "$round" "$status" >> "$out" <<'PY'
import json, struct, sys
path, took, code, name, rnd, status = sys.argv[1:]
b = open(path, 'rb').read()
rate, bits, ch = struct.unpack('<I', b[24:28])[0], struct.unpack('<H', b[34:36])[0], struct.unpack('<H', b[22:24])[0]
seconds = (len(b) - 44) / (bits // 8) / max(ch, 1) / rate if len(b) >= 44 else 0
print(json.dumps({"arm": name, "round": int(rnd), "thermal_before": int(status), "http": int(code),
                  "audio_s": round(seconds, 2), "took_s": round(float(took), 2),
                  "realtime": round(seconds / float(took), 2)}))
PY
            tail -1 "$out"
        else
            echo "{\"arm\": \"$name\", \"round\": $round, \"ok\": false}" | tee -a "$out"
        fi
        stop; sleep 3
    done
done
