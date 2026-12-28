# Saved speeds

The only values a new build's speed is compared with. An earlier version is never built or run again, for any reason
(D298). A phone run of a new build adds its section on top, with the phone's state; earlier sections stay as written.
A value that was not recorded reads "not recorded" and stays so.

Tokens per second, from `sdk/scripts/bench.sh speed`, on the OnePlus 13 (CPH2649, SM8750, Android 17).

## b13729, 2026-12-28 (F253), the values to compare with

Two rounds an arm, five for the GPU arms.

| Arm | Prompt | Reply |
|---|---|---|
| `qwen-npu` | 2,166 to 2,174 | 18.0 |
| `qwen-gpu` | 243, one low round 183 | 16.2 to 16.4, two low rounds 14.7 and 15.0 |
| `qwen-cpu` | 57.4 to 57.9 | 12.5 to 12.8 |
| `lfm-npu` | 4,979 to 4,998 | 44.2 to 44.4 |
| `lfm-gpu` | 623 to 626, two low rounds 474 | 38.4 to 38.5, two low rounds 34.0 and 34.3 |
| `lfm-cpu` | 168 to 170 | 34.1 to 35.0 |

State: on AC power, thermal status 0, battery 39.7 to 40.0 °C, CPU caps 1,785 to 2,227 MHz (six cores) and 1,689 MHz
(two). Every low GPU round started at a six-core cap of 1,785 or 1,997 MHz and every other GPU round at 2,227: compare
GPU arms at the same cap.

| Other measurement | Value | State |
|---|---|---|
| Speech on the NPU, times real time | 1.94 | battery 40.0 °C or less |
| Cold start, to first and to full display (budgets 450, 700 ms) | 343 ms, 376 ms | see below |
| 300-chat list's fling, overrun P90, P99 (budgets 0, 4 ms) | -1.21 and -1.11 ms, 0.16 and 0.25 ms | |
| 300-message chat's fling, overrun P90 (budget 0 ms) | -0.83, -0.80 ms | |
| 300-message chat's fling, CPU time P90 (budget 7 ms) | 7.01, 7.12 ms | |
| Model sheet, overrun P90 (budget 0 ms) | -0.39 ms | |
| Layout switch, overrun P90 (budget 0 ms) | -0.33 ms | |
| Streaming, overrun P90 (budget 0 ms) | 1.53, -0.97 ms | |
| Heap kept while streaming (budget 64 MB) | 26.0, 26.1 MB | |

The demo's benchmarks each began with the battery at 40 °C or less; the CPU caps were not recorded while they ran.
Where a row has two values, the second is a rerun of the scrolling and streaming benchmarks the same day; it ended at
35.6 °C with the caps at 2,400 and 3,802 MHz.

## b13458, 2026-12-18 (F249)

| Arm | Prompt | Reply |
|---|---|---|
| `qwen-npu` | 1,986 to 2,007 | 17.2 to 17.3 |
| `qwen-gpu` | 240 | 15.5 to 15.6 |
| `qwen-cpu` | not recorded; last known 42.1 to 56.2 (b13151) | 12.2 to 12.6, one low round 3.5 |
| `lfm-npu` | 4,800 to 5,172 | 42.2 to 42.3 |
| `lfm-gpu` | 470 to 626 | 36.6 to 36.8, one low round 32.4 |
| `lfm-cpu` | 157 to 165 | 33.0 to 33.3 |

State: on AC power, thermal status 0, battery 39.4 to 40.0 °C, CPU caps 1,785 to 2,227 MHz (six cores) and 1,689 MHz
(two). The low rounds are swings from other load on the phone (F233).

| Other measurement | Value | State |
|---|---|---|
| Speech on the NPU, times real time | 1.81 | cool phone |
| The same, straight after the contract run | 0.73 | battery 44 °C |
| Real-model run, first open to first token | 85.9 s | not recorded |
| 300-message chat's fling, CPU time P90 (budget 7 ms) | 7.38 ms | 36.4 °C, six-core cap 2,400 MHz |
| Model sheet, overrun P90 (budget 0 ms) | 0.16 ms | as above |
| Layout switch, overrun P90 (budget 0 ms) | 0.66 ms | as above |
| Streaming, overrun (budget 0 ms) | 0.06 ms; -0.11 ms when cooler | 41 °C; not recorded |
| Heap kept while streaming (budget 64 MB) | 26.0 MB | not recorded |

## b13151, 2026-12-11 (F235; second readings from 2026-12-18, F249)

| Arm | Prompt | Reply |
|---|---|---|
| `qwen-npu` | 1,913 to 1,984 | 17.4 to 17.5 |
| `qwen-gpu` | 140 to 187 | 14.1 to 15.2 |
| `qwen-cpu` | 42.1 to 56.2 | 10.5 to 12.9 |
| `lfm-npu` | 4,678 to 4,971 | 42.3 to 42.6 |
| `lfm-gpu` | 486 to 488 | 36.2 to 36.7 |
| `lfm-cpu` | 120 to 163 | 30.0 to 33.6 |

State on 2026-12-11: on AC power, thermal status 0, battery 38.2 to 40.9 °C, CPU caps 1,785 to 2,227 MHz (six cores)
and 1,689 MHz (two).

## Drafting on the GPU, b12979, 2026-12-04 (F222)

Qwen3.5 4B, upstream's llama-server from `research/ph/gpu-drafting/abort.sh`, with that folder's Q6_K patch. Each case
after thermal status 1 or lower and the battery at 40 °C or less.

| Request | Case | Prompt | Reply |
|---|---|---|---|
| Summary | plain | 181 | 16.2 |
| | MTP | 168 | 8.4 |
| | DFlash | 173 | 6.8 |
| JSON | plain | 187 | 15.8 |
| | MTP | 174 | 14.3 |
| | DFlash | 135 | 12.5 |
| | n-gram | 140 | 12.0 |
