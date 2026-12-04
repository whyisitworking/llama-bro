"""Summarises ab.sh's lines: per arm, the median prompt and reply speeds over the rounds, and how the reply compares
with the CPU's (identical, or the number of leading words they share, and the words after the first difference).

usage: python3 summary.py RESULTS.jsonl
"""
import json
import statistics
import sys
from collections import defaultdict

rows = [json.loads(line) for line in open(sys.argv[1]) if line.strip()]
ok = [r for r in rows if r.get("ok", True)]
by_arm = defaultdict(list)
for r in ok:
    by_arm[r["arm"]].append(r)
cpu = {r["round"]: r["content"] for r in by_arm.get("cpu", [])}


def shared_words(a: str, b: str) -> int:
    n = 0
    for x, y in zip(a.split(), b.split()):
        if x != y:
            break
        n += 1
    return n


print(f"{'arm':14} {'rounds':>6} {'prompt t/s':>11} {'reply t/s':>10}  output against the CPU")
for arm, rs in by_arm.items():
    p = statistics.median(r["prompt_tps"] for r in rs)
    d = statistics.median(r["predicted_tps"] for r in rs)
    outputs = {r["content"] for r in rs}
    note = "deterministic" if len(outputs) == 1 else f"{len(outputs)} different replies over the rounds"
    if arm != "cpu" and cpu:
        ref = next(iter(cpu.values()))
        got = rs[0]["content"]
        if got == ref:
            cmp = "identical"
        else:
            n = shared_words(got, ref)
            cmp = f"first {n} of {len(ref.split())} words shared; then {' '.join(got.split()[n:n + 6])!r} " \
                  f"against {' '.join(ref.split()[n:n + 6])!r}"
    else:
        cmp = "the reference"
    print(f"{arm:14} {len(rs):>6} {p:>11.1f} {d:>10.2f}  {cmp} ({note})")
failed = [r for r in rows if not r.get("ok", True)]
if failed:
    print("failed:", [(r["arm"], r["round"]) for r in failed])
