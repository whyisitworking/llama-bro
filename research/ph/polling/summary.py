"""Summarises polling/ab.sh: per mode and round, the requests answered in five minutes, the median prompt and reply
speeds, and the NPU's (nsp) and skin temperatures over the run (median and maximum, from the sampler's CSV), and the
highest thermal status.

usage: python3 summary.py OUT_DIR
"""
import csv
import json
import statistics
import sys
from collections import defaultdict
from pathlib import Path

out = Path(sys.argv[1])
reqs = defaultdict(list)
for line in (out / "requests.jsonl").read_text().splitlines():
    r = json.loads(line)
    reqs[(r["mode"], r["round"])].append(r)

print(f"{'mode':7} {'round':>5} {'requests':>8} {'prompt t/s':>10} {'reply t/s':>9} {'nsp med/max C':>14} "
      f"{'skin med/max C':>15} {'status max':>10}")
for (mode, rnd), rs in sorted(reqs.items(), key=lambda kv: (kv[0][0], kv[0][1])):
    p = statistics.median(r["prompt_tps"] for r in rs)
    d = statistics.median(r["predicted_tps"] for r in rs)
    rows = list(csv.DictReader((out / f"{mode}-r{rnd}.csv").read_text().splitlines()))
    nsp = [float(x["nsp_max"]) for x in rows if x.get("nsp_max")]
    skin = [float(x["skin"]) for x in rows if x.get("skin")]
    st = [int(x["status"]) for x in rows if x.get("status", "").strip().isdigit()]
    temps = (f"{statistics.median(nsp):.1f}/{max(nsp):.1f}" if nsp else "n/a")
    skins = (f"{statistics.median(skin):.1f}/{max(skin):.1f}" if skin else "n/a")
    print(f"{mode:7} {rnd:>5} {len(rs):>8} {p:>10.1f} {d:>9.2f} {temps:>14} {skins:>15} {max(st) if st else 'n/a':>10}")
