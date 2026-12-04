"""Summarises agree.sh's lines: per prompt, how many leading words the NPU's new and old paths share with the CPU's
reply, and whether new and old are identical; then the totals.

usage: python3 agree_summary.py AGREE.jsonl
"""
import json
import sys
from collections import defaultdict

rows = [json.loads(line) for line in open(sys.argv[1]) if line.strip()]
by = defaultdict(dict)
for r in rows:
    by[r["prompt"]][r["arm"]] = r["content"]


def shared(a: str, b: str) -> int:
    n = 0
    for x, y in zip(a.split(), b.split()):
        if x != y:
            break
        n += 1
    return n


tot = {"new": 0, "old": 0, "words": 0, "same_new_cpu": 0, "same_old_cpu": 0, "same_new_old": 0}
print(f"{'prompt':>6} {'cpu words':>9} {'new~cpu':>8} {'old~cpu':>8} {'new==old':>8}")
for p in sorted(by):
    arms = by[p]
    cpu, new, old = arms.get("cpu", ""), arms.get("new", ""), arms.get("old", "")
    n, o = shared(new, cpu), shared(old, cpu)
    tot["new"] += n; tot["old"] += o; tot["words"] += len(cpu.split())
    tot["same_new_cpu"] += new == cpu; tot["same_old_cpu"] += old == cpu; tot["same_new_old"] += new == old
    print(f"{p:>6} {len(cpu.split()):>9} {n:>8} {o:>8} {str(new == old):>8}")
print(f"leading words shared with the CPU: new {tot['new']}, old {tot['old']} of {tot['words']}; identical to the CPU: "
      f"new {tot['same_new_cpu']}, old {tot['same_old_cpu']} of {len(by)}; new identical to old: {tot['same_new_old']}")

# Token by token, when the lines carry log-probabilities (agree.sh since F219): for each NPU arm against the CPU, the
# tokens shared before the first difference, the chosen tokens' |delta log-probability| over that shared stretch
# (p95 and max, as F149), and at each first difference the CPU's gap between its own token and the arm's (a near-tie
# when small).
if any("tokens" in r for r in rows):
    import statistics as st
    arms = sorted({r["arm"] for r in rows if r["arm"] != "cpu"})
    print()
    print(f"{'arm':10} {'tokens shared':>14} {'|dlp| p95':>10} {'|dlp| max':>10} {'gaps at the first difference (CPU top-1 vs arm)':>48}")
    for arm in arms:
        shared_n, total, deltas, gaps = 0, 0, [], []
        for p in sorted(by):
            c = next((r for r in rows if r["prompt"] == p and r["arm"] == "cpu"), None)
            x = next((r for r in rows if r["prompt"] == p and r["arm"] == arm), None)
            if not c or not x:
                continue
            ct, xt = c["tokens"], x["tokens"]
            total += len(ct)
            i = 0
            while i < min(len(ct), len(xt)) and ct[i]["t"] == xt[i]["t"]:
                deltas.append(abs(ct[i]["lp"] - xt[i]["lp"]))
                i += 1
            shared_n += i
            if i < min(len(ct), len(xt)):
                alt = dict((t, lp) for t, lp in ct[i]["alt"])
                gap = ct[i]["lp"] - alt[xt[i]["t"]] if xt[i]["t"] in alt else None
                gaps.append("n/a" if gap is None else f"{gap:.2f}")
        p95 = sorted(deltas)[int(0.95 * (len(deltas) - 1))] if deltas else float("nan")
        mx = max(deltas) if deltas else float("nan")
        print(f"{arm:10} {f'{shared_n}/{total}':>14} {p95:>10.3f} {mx:>10.3f} {' '.join(gaps):>48}")
