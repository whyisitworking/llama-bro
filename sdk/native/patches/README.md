# llama.cpp patches

The SDK never edits the llama.cpp submodule. Every change to it is a patch here, applied in name order to a build copy
(`sdk/native/build/llama.cpp`) by `sdk/native/scripts/prepare-llama.sh`, which Gradle's `prepareLlama` task runs before
every native build. A patch that no longer applies stops the build. Each speed patch must have won an A/B on the phone
([D10](../../../docs/decisions.md#d10)); a functional patch, such as `0003`, is checked by tests instead.

| Patch | Origin | Why | Evidence | Drop when |
|---|---|---|---|---|
| `0002-bf16-neon-vec-dot.patch` | Upstream PR [#30432](https://github.com/ggml-org/llama.cpp/pull/30432) (head `cde3115c`), unmerged at b13876 (2027-01-01) | ggml-cpu has no ARM path for BF16 dot products (issue [#29917](https://github.com/ggml-org/llama.cpp/issues/29917)); the CPU image encoder with a BF16 projector 16.5 s → 3.1 s | F123, F127 | #30432, or another ARM BF16 path, is in the pinned build |
| `0003-load-progress-stop-hook.patch` | Ours; written up as reference for upstream ([upstream-pr.md](../../../research/ph/load-cancel/upstream-pr.md)), nothing posted | A cancelled load can't stop reading weights: llama-server's load progress callback always says go on. The patch adds `server_context::set_load_abort_callback`, asked before the 200 ms throttle, for the text model, the draft and the image encoder ([D67](../../../docs/decisions.md)). Ported to b12479's server refactor without a change in behaviour: the same three load stages call the same callback (F163). Stages without a progress call (context creation, warm-up, kernel compile) can't be stopped, though with an mmproj or a draft a cancel during the text model's is caught at the next stage's first tick (`server-context.cpp` ~1315-1404 at b12479, patched). Functional, not speed: no A/B; checked by the `load_stops_*` native tests and the phone timing | F145, F163 | Upstream has an equivalent hook (or its progress callback lets an embedder stop the load) |
| `0005-lfm3a-depthformer-no-cpu-ops.patch` | Ours; upstream fact sheet to be written (`research/ph/speech-output/`), nothing posted; the per-codebook half is upstream since b13338 (#34349, D290) | LFM3-Omni's depthformer (the part that samples each audio frame's codes) looked its codebook rows up through a flattened view of `a.gen.code.embd.weight`, the logits matmul's weight, and built its positions with `ggml_arange`. On Hexagon the first reads tiled bytes as rows (every `/tts` an empty WAV, F155) and the second is unsupported, so every pass hopped NPU → CPU → NPU. Upstream #34349 now reads each codebook's row from its own table, as the patch did; the patch keeps the other half and passes the positions in (`inp_pos_cb`). The graph then has no CPU op on the NPU: the depthformer 30.3 → 15.8 ms per frame (F156, both halves at b12479). The same numbers on the CPU and Metal (byte-identical WAV). Functional and speed: checked by `omni_tts_same_audio_as_upstream` (native, the CPU audio unchanged) and `check.sh --device`'s `device-speech` (audio on the NPU, no unsupported op, at least 1.5× real time) | F155, F156, D290 | Upstream's LFM3-Audio graph takes the depthformer's positions as input (`tools/mtmd/models/lfm3a-gen.cpp`, `build_gen_code`), or Hexagon supports `ARANGE` |
| `0008-lfm3-speech-tail-guard.patch` | Ours; measured on 600 realtime replies (`research/voice/`), nothing posted | In a captioned (text-and-audio) reply, LFM3-Omni speaks the rest of its text with audio alone after `<|text_end|>` and in about 1.6% of replies never samples the end-of-audio code: it loses its place and plays near-silence with noise bursts, or garbled speech, until the context is full. Upstream's loop matches Liquid's reference, which relies on the caller's token cap. The patch watches the speech after the text ends in LFM3's helper: 3 s of near-silence (80 ms frames under RMS 0.004) or more than 5 audio frames per text token plus 13 turns the next frame into the end-of-audio frame and ends the response. Stopped all 10 failures in 600 replies (400 to choose the thresholds, 200 fresh) and cut no clean reply; clean replies are byte-identical. Functional: checked by the sweep and its replay (`realtime-sweep.sh`, `tail-guard-sim.py`), by `omni_tts_same_audio_as_upstream` (TTS untouched) and by ear | F167, D96 | The model ends its speech reliably (a later LFM3 release), or upstream bounds audio after the text itself |
| `0009-gemma4-schema-no-thought.patch` | Upstream PR [#30722](https://github.com/ggml-org/llama.cpp/pull/30722) (head `5fc64138`), unmerged at b13876 (2027-01-01) | With Gemma 4, a JSON schema and thinking off, the response grammar still allowed a thought before the JSON, so typed output with Think off ran out of tokens on half of eight requests (Gemma 4 E2B, F223). The patch, as the PR has it, allows only an empty thought channel when thinking is off. Functional: checked by the native `gemma4_schema_grammar_gates_thinking`, which fails without it | F223, D262 | #30722, or another fix that gates Gemma 4's schema grammar on `enable_thinking`, is in the pinned build |
| `0010-hexagon-stall-limit-and-reset.patch` | Ours; nothing posted | The host waits for the NPU's response with no limit, so an NPU that stops answering hangs the request for good (F240, F250). The patch gives a wait 10 s (the longest normal one measured is 188 ms, F251), then kills the NPU's process with `FASTRPC_REMOTE_PROCESS_KILL` and opens a new session at the next graph, or when a buffer is freed, because the driver keeps a killed session's memory until then (F252); the weights and the KV cache are host memory and stay, and so do the fences that live events point to. An event's wait has the same limit. `ggml_backend_stall_count`, a new entry of the backend's `get_proc_address`, counts the times, because `ggml_backend_synchronize` can't report a failure. A session group over several NPUs is left as upstream has it. `GGML_HEXAGON_TEST_STALL`, set when the backend loads, lets a test withhold one response ([D296](../../../docs/decisions.md#d296)). Functional: checked on the phone by `StallDeviceTest` | F250, F251 | Upstream limits the wait and recovers the session |
| `0011-server-fail-on-device-stall.patch` | Ours; nothing posted | After a stall `llama_decode` still returns 0 and the outputs are an earlier batch's, so llama-server would go on with a wrong answer (F251). The patch compares every backend's `ggml_backend_stall_count` after each step that computes: when it moved, the running tasks fail with a new error type, `device_error`, naming the device, and the slots' prompts and the prompt cache are cleared; with nothing running they are only cleared. A stall while the model loads fails the load. Functional: checked by the `device_stall_*` native tests, which fail without it | F251, D296 | Upstream's `llama_synchronize` or `llama_decode` reports a failed pass and llama-server fails the tasks on it |

Dropped at b12979 (F218, D256): `0001-hexagon-gdn-long-batch.patch` (F7, F8, F121, F149, F163, D80), which let
Hexagon's fast chunked delta-net kernel take batches longer than K with MTP. It still applies but can no longer take
effect: every GDN call now passes K = 1 (`src/models/delta-net-base.cpp:36`, `:268`), and MTP on Qwen3.5 uses GDN
replay instead (`src/llama-context.cpp:193-194`; PR #31669, +114% on the phone against the patch's +70%, F149).
`0007-hexagon-poll-noblock.patch` (F162): upstream now reads without blocking on a zero timeout wherever the symbol
loaded (`htp-drv.cpp:190-191`), which is what the patch did, and the patch no longer applies.

Dropped: `0004-hybrid-swa-checkpoint-restore.patch` (F153, D91), at b12653 (F180, D137). Upstream fixed the same bug in
#32434 (`52975342f`): llama-server now passes `get_reuse` an `n_swa_reuse` of 0 for recurrent and hybrid models
(`server-context.cpp`), where the patch passed 0 for memory that cannot be partly removed. The two rules agree on every
model we ship (the LFM3 family is hybrid, and full-attention and SWA-only models are neither), and the
`hybrid_swa_cache_*` native tests, which fail without the fix, pass at b12653 without the patch.

Dropped: `0005-hexagon-keep-shared-weights-flat.patch` (F155), which kept any weight read by an op other than a matmul
out of Hexagon's tiled layout. Patch 0005 above removes the only such read in the models we ship, and the keep-flat
version sent that matmul to the CPU. It is kept at `research/ph/speech-output/hexagon-keep-shared-weights-flat.patch`
for a model that needs it.

Dropped: `0006-embd-only-output-skips-lm-head.patch` (F156, F165, D111), which left LFM3-Omni's text head out of
speech-only frames: 38.3 → 33.8 ms per frame on the NPU, speech 2.0 → 2.3 times real time. Its 297 lines changed
`llama.h`'s output flags across nine files, the costliest patch to carry at each upgrade, for headroom speech no
longer needs. It is kept at `research/ph/speech-output/embd-only-output-skips-lm-head.patch`; drop it from there too
once upstream makes the two output flags differ.

Kept outside the build: the four Vulkan patches that make ggml-vulkan run on the Adreno 830 (Qualcomm's upstream PRs
#30824, #30826 and #30821, and ours) are in [`research/vulkan-adreno/patches/`](../../../research/vulkan-adreno/patches/),
because Vulkan is not in the build and is slower than the CPU and OpenCL there (D31, F174).

**At every llama.cpp upgrade** (the checklist in [CONTRIBUTING.md](../../../CONTRIBUTING.md#upgrading-llamacpp)), check
each row's "Drop when" first. For a patch from an upstream PR:
`gh pr view <number> --repo ggml-org/llama.cpp --json state,mergeCommit` and, if merged,
`git -C sdk/native/third_party/llama.cpp merge-base --is-ancestor <mergeCommit> HEAD`. If the fix is in the new pin,
delete the patch and its row, and record it in the upgrade's finding. If the PR changed before merging, use the merged
version, not the one carried here.
