#!/usr/bin/env bash
# ready.sh (D301) on small stand-in files and a stub adb: it names what is missing, and passes when nothing is.
# usage: bash sdk/scripts/tests/ready-test.sh
here="$(cd "$(dirname "$0")" && pwd)"; ready="$here/../ready.sh"
S="$(mktemp -d)"; trap 'rm -rf "$S"' EXIT
mkdir -p "$S/bin" "$S/models"
cat > "$S/bin/adb" <<'STUB'
#!/usr/bin/env bash
case "$*" in
    *sys.boot_completed) printf '%s\r\n' "${STUB_BOOTED-1}" ;;
    *SurfaceFlinger) printf 'GLES: Google, %s, OpenGL ES 3.1\r\n' "${STUB_RENDERER:-Apple M5}" ;;
    *"wm density") printf 'Physical density: 420\r\n%b' "${STUB_DENSITY:-}" ;;
esac
STUB
# the load of a quiet machine, then of a busy one
cat > "$S/bin/uptime" <<'STUB'
#!/usr/bin/env bash
echo " 3:00  up 20 days, 2 users, load averages: ${STUB_LOAD:-0.50} 1.00 1.00"
STUB
chmod +x "$S/bin/adb" "$S/bin/uptime"
export PATH="$S/bin:$PATH" LB_MODELS_DIR="$S/models" LB_TEST_DFLASH="$S/models/draft.gguf"
unset LB_TEST_MODEL LB_MAX_LOAD
# the MTP name comes early in a file longer than a pipe holds, as in a real header: a reader that stops there is no error
{ printf 'GGUF blk.32.nextn.enorm.weight'; head -c 2000000 /dev/zero; } > "$S/models/Qwen3.5-4B-Q4_K_M.gguf"
for f in gemma-3-4b-it-qat-UD-Q4_K_XL Llama-3.2-3B-Instruct-Q4_K_M draft; do printf GGUF > "$S/models/$f.gguf"; done

fails=0
expect() {  # expect EXIT TEXT NAME [ENV=...]... -- ARGS: the exit code, and TEXT in what it prints
    local want="$1" text="$2" name="$3" out got; shift 3
    local env=(); while [ "$1" != -- ]; do env+=("$1"); shift; done; shift
    out="$(env ${env[@]+"${env[@]}"} bash "$ready" "$@" 2>&1)"; got=$?
    if [ "$got" = "$want" ] && [[ "$out" == *"$text"* ]]; then echo "ok   $name"
    else echo "FAIL $name (exit $got, want $want): $out"; fails=1; fi
}
expect 0 ready "everything is there" -- --steps native,hub-golden,contract,jvm,e2e
expect 0 ready "steps that read nothing need nothing" LB_MODELS_DIR=/nonexistent STUB_LOAD=900.00 -- --steps api,lint
expect 1 "this machine is busy" "a busy machine" STUB_LOAD=900.00 -- --steps e2e
expect 0 ready "a busy machine, run all the same" STUB_LOAD=900.00 LB_MAX_LOAD=0 -- --steps e2e
expect 0 ready "an emulator as it should be" -- --steps device --emulator emulator-5554
expect 1 "draws in software" "an emulator without the GPU" STUB_RENDERER="SwiftShader Device" -- --steps device --emulator emulator-5554
expect 1 "density override (443)" "an emulator with a density override" STUB_DENSITY='Override density: 443\r\n' -- --steps device --emulator emulator-5554
expect 1 "hasn't booted" "an emulator that isn't up" STUB_BOOTED= -- --steps device --emulator emulator-5554
rm "$S/models/gemma-3-4b-it-qat-UD-Q4_K_XL.gguf"
expect 1 "missing: $S/models/gemma" "a model that is gone" -- --steps hub-golden
{ printf 'GGUF blk.31.attn_q.weight'; head -c 2000000 /dev/zero; } > "$S/models/Qwen3.5-4B-Q4_K_M.gguf"
expect 1 "no MTP layers" "the Qwen file without MTP" -- --steps native
expect 1 "missing: $S/models/gemma" "both problems at once" -- --steps native
printf '<html>' > "$S/models/Qwen3.5-4B-Q4_K_M.gguf"
expect 1 "not a GGUF" "a download that isn't a model" -- --steps contract
exit $fails
