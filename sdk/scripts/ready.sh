#!/usr/bin/env bash
# Before a check run: is everything it needs here? Prints every problem at once and takes seconds, so a missing file or a
# wrong setting is found before the run, not half an hour into it (D301). check.sh and demo/scripts/check.sh call it
# first. It changes nothing.
#   models    the large GGUFs the chosen steps read are there and are GGUFs, and the Qwen3.5 4B one has its MTP layers
#   golden    `jvm` reads what `hub-golden` wrote: it is there, or `hub-golden` runs too
#   load      the machine isn't so busy that the steps with time limits fail for that alone (F257)
#   emulator  it has booted, draws with the machine's GPU (F234) and has no density override
#
# usage: ready.sh --steps a,b [--emulator SERIAL]    exits 1 when something is missing
# env:   LB_MODELS_DIR, LB_TEST_MODEL, LB_TEST_DFLASH as in check.sh; LB_MAX_LOAD the highest 1-minute load average per
#        CPU core (default 2; 0: don't look)
set -uo pipefail

steps="" emulator=""
while [ $# -gt 0 ]; do
    case "$1" in
        --steps) steps=",${2// /,},"; shift ;;
        --emulator) emulator="$2"; shift ;;
        *) echo "unknown argument: $1"; exit 2 ;;
    esac
    shift
done
[ -n "$steps" ] || { echo "usage: ready.sh --steps a,b [--emulator SERIAL]"; exit 2; }

sdk="$(cd "$(dirname "$0")/.." && pwd)"
models="${LB_MODELS_DIR:-$HOME/Downloads}"
qwen="${LB_TEST_MODEL:-$models/Qwen3.5-4B-Q4_K_M.gguf}"
draft="${LB_TEST_DFLASH:-$HOME/llamabro-models/Qwen3.5-4B-DFlash-Q8_0.gguf}"
problems=()
runs() { local s; for s in "$@"; do [[ "$steps" == *",$s,"* ]] && return 0; done; return 1; }
is_gguf() { [ "$(head -c 4 "$1" 2> /dev/null)" = GGUF ]; }
need() {  # need FILE SOURCE
    [ -f "$1" ] || { problems+=("missing: $1 (from huggingface.co/$2)"); return 1; }
    is_gguf "$1" || { problems+=("not a GGUF, perhaps a download that stopped: $1"); return 1; }
}

if runs native contract server-contract e2e device; then
    # the tensor names are in the header, in the file's first megabytes
    if need "$qwen" unsloth/Qwen3.5-4B-MTP-GGUF && [ -z "${LB_TEST_MODEL:-}" ] &&
        ! LC_ALL=C grep -aq nextn <(head -c 30000000 "$qwen"); then   # not a pipe: pipefail would see head's SIGPIPE
        problems+=("no MTP layers in $qwen: the tests need the file from huggingface.co/unsloth/Qwen3.5-4B-MTP-GGUF")
    fi
    need "$draft" "models?search=Qwen3.5-4B-DFlash"
fi
if runs native hub-golden; then
    need "$models/gemma-3-4b-it-qat-UD-Q4_K_XL.gguf" unsloth/gemma-3-4b-it-qat-GGUF
    need "$models/Llama-3.2-3B-Instruct-Q4_K_M.gguf" unsloth/Llama-3.2-3B-Instruct-GGUF
fi
if runs hub-golden && ! runs native; then need "$models/Qwen3.5-4B-Q4_K_M.gguf" unsloth/Qwen3.5-4B-MTP-GGUF; fi
if runs jvm && ! runs hub-golden && [ ! -f "$sdk/native/build/check/hub-golden/gguf-offsets.json" ]; then
    problems+=("jvm reads what hub-golden writes, and it isn't there: add hub-golden to the steps")
fi

max="${LB_MAX_LOAD:-2}"
if [ "$max" != 0 ] && runs native contract server-contract e2e device journey; then
    cores="$(getconf _NPROCESSORS_ONLN)"
    load="$(uptime | sed -E 's/.*load averages?: *([0-9]+)[.,]?([0-9]*).*/\1.\2/')"
    if awk -v l="$load" -v c="$cores" -v m="$max" 'BEGIN { exit !(l > c * m) }'; then
        problems+=("this machine is busy: load $load on $cores cores; wait, or set LB_MAX_LOAD=0 to run all the same")
    fi
fi

if [ -n "$emulator" ]; then
    if [ "$(adb -s "$emulator" shell getprop sys.boot_completed 2> /dev/null | tr -d '\r')" != 1 ]; then
        problems+=("$emulator isn't on adb, or hasn't booted")
    else
        if [[ "$(adb -s "$emulator" shell dumpsys SurfaceFlinger 2> /dev/null | grep GLES)" == *[Ss]wift[Ss]hader* ]]; then
            problems+=("$emulator draws in software: start it with -gpu host")
        fi
        density="$(adb -s "$emulator" shell wm density 2> /dev/null | tr -d '\r' | sed -n 's/^Override density: //p')"
        [ -z "$density" ] ||
            problems+=("$emulator has a density override ($density): adb -s $emulator shell wm density reset")
    fi
fi

if [ ${#problems[@]} -gt 0 ]; then
    echo "not ready:"
    printf '  - %s\n' "${problems[@]}"
    exit 1
fi
echo "ready"
