#!/usr/bin/env bash
# The longest time the host waits for one NPU response in normal work: b13458's llama-server with the spike's backend
# (SPIKE_LOG_WAITS), one request each. Usage: ANDROID_SERIAL=<serial> waits.sh IMAGE
set -euo pipefail
: "${ANDROID_SERIAL:?set ANDROID_SERIAL}"
image="$1"; dir=/data/local/tmp/lb-stall-waits; m=/data/local/tmp/lb-spike/models; port=18087
tmp="$(mktemp -d)"
here="$(cd "$(dirname "$0")" && pwd)"; native="$here/../../../sdk/native"
adb shell "rm -rf $dir && mkdir -p $dir && cp /data/local/tmp/lb-contract/bin/* $dir/"
adb push "$native/build/spike-waits/libggml-hexagon.so" "$native/build/spike/libggml-htp-v79.so" "$dir/" >/dev/null
adb forward tcp:$port tcp:$port >/dev/null
stop() { adb shell "[ -f $dir/pid ] && kill \$(cat $dir/pid) 2>/dev/null; rm -f $dir/pid" || true; }
trap 'stop; rm -r "$tmp"; adb forward --remove tcp:$port >/dev/null 2>&1 || true' EXIT
serve() { # NAME MODEL MMPROJ
    adb shell "cd $dir && (SPIKE_LOG_WAITS=1 LD_LIBRARY_PATH=$dir ADSP_LIBRARY_PATH=$dir nohup ./llama-server -m $m/$2 --mmproj $m/$3 \
        -c 4096 -np 1 --fit off -dev HTP0 -ngl 99 --port $port > $1.log 2>&1 & echo \$! > pid)"
    for _ in $(seq 1 60); do curl -sf -m 2 "http://127.0.0.1:$port/health" >/dev/null && return; sleep 1; done
    adb shell "tail -5 $dir/$1.log"; return 1
}
report() { echo "== $1"; adb shell "grep SPIKE $dir/$1.log | tail -3"; }
python3 - "$image" > "$tmp/req.json" <<'P'
import base64, json, sys
url = "data:image/jpeg;base64," + base64.b64encode(open(sys.argv[1], "rb").read()).decode()
print(json.dumps({"max_tokens": 32, "messages": [{"role": "user", "content": [
    {"type": "image_url", "image_url": {"url": url}}, {"type": "text", "text": "What is this?"}]}]}))
P
cool() { # thermal status 1 or lower, 40 °C or less
    for _ in $(seq 1 30); do
        t="$(adb shell 'dumpsys battery | sed -n "s/.*temperature: //p"')" h="$(adb shell 'dumpsys thermalservice | sed -n "s/Thermal Status: //p" | head -1')"
        echo "battery $t thermal $h"
        if [ "$t" -le 400 ] && [ "$h" -le 1 ]; then return; fi
        sleep 60
    done
    return 1
}
cool
serve image Qwen3.5-4B-Q4_K_M.gguf mmproj-F16.gguf
curl -s -m 90 "http://127.0.0.1:$port/v1/chat/completions" -d "@$tmp/req.json" | cut -c1-300; echo
report image; stop; sleep 2; cool
serve speech LFM3-Omni-2B-Q4_K_M.gguf mmproj-LFM3-Omni-2B-Q8_0.gguf
curl -s -m 60 "http://127.0.0.1:$port/tts" -d '{"input": "The sky is blue because small particles scatter blue light the most.", "voice": "female", "seed": 42}' -o "$tmp/out.wav" -w '%{http_code} %{size_download} bytes\n'
report speech
