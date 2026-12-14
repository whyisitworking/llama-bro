"""The Performance page's charts, drawn from research/bench/results.json with the numbers bench.py checks (D289).

Each chart is one measure on one zero-based axis: a bar for the median, a thin line from the lowest round to the
highest, and the fastest chip of each model in the accent and named in words. Hovering or focusing a row shows its
rounds. The tables under the charts carry every number as text.
"""

import html

MODELS = [("qwen", "Qwen3.5 4B"), ("lfm", "LFM3-Omni 2B")]
CHIPS = [("npu", "NPU"), ("gpu", "GPU"), ("cpu", "CPU")]


def _row(bench, results, arm, field, label, group, unit, divisor=1):
    entry = results["arms"].get(arm, {})
    v = bench.value(results, arm, field, divisor)
    if v is None:
        return None
    lo = bench.value(results, arm, field, divisor, "min")
    hi = bench.value(results, arm, field, divisor, "max")
    rounds = entry.get("rounds", 1)
    tip = f"{group}, {label}: {bench.number(v)} {unit}"
    tip += f", median of {rounds} rounds, {bench.number(lo)} to {bench.number(hi)}" if rounds > 1 else ", one run"
    return {"label": label, "group": group, "v": v, "lo": lo, "hi": hi, "unit": unit, "tip": tip,
            "shown": bench.number(v)}


def _chart(title, note, rows, unit, best_per_group=True):
    rows = [r for r in rows if r]
    top = max(max(r["hi"] or r["v"], r["v"]) for r in rows) * 1.04
    if best_per_group:
        for group in {r["group"] for r in rows}:
            best = max((r for r in rows if r["group"] == group), key=lambda r: r["v"])
            best["best"] = True
    out = [f'<figure class="chart glass"><figcaption><b>{html.escape(title)}</b><span>{html.escape(note)}</span>'
           f"</figcaption>"]
    group = None
    for r in rows:
        if r["group"] != group:
            group = r["group"]
            out.append(f'<div class="chart-group">{html.escape(group)}</div>')
        w = r["v"] / top * 100
        whisker = ""
        if r["lo"] is not None and r["hi"] is not None and r["hi"] > r["lo"]:
            whisker = (f'<i class="range" style="left:{r["lo"] / top * 100:.2f}%;'
                       f'width:{(r["hi"] - r["lo"]) / top * 100:.2f}%"></i>')
        best = ' best' if r.get("best") else ""
        mark = '<em>fastest</em>' if r.get("best") else ""
        out.append(f'<div class="chart-row{best}" tabindex="0" data-tip="{html.escape(r["tip"], quote=True)}">'
                   f'<span class="chart-label">{html.escape(r["label"])}</span>'
                   f'<span class="track"><i class="bar" style="width:{w:.2f}%"></i>{whisker}</span>'
                   f'<span class="chart-value">{r["shown"]} <small>{html.escape(unit)}</small>{mark}</span></div>')
    out.append("</figure>")
    return "\n".join(out)


def performance(results, bench):
    def chips(field, unit, divisor=1):
        return [_row(bench, results, f"{m}-{c}", field, chip, name, unit, divisor)
                for m, name in MODELS for c, chip in CHIPS]

    ladder_rows = [_row(bench, results, f"{arm}-{c}", "predictedTps", chip, f"{name} {size}", "t/s")
                   for arm, name, size in bench.LADDER for c, chip in CHIPS]
    drafting = [
        _row(bench, results, "edit-off", "predictedTps", "No drafting", "A code edit", "t/s"),
        _row(bench, results, "edit-ngram-mtp", "predictedTps", "n-gram, then MTP", "A code edit", "t/s"),
        _row(bench, results, "json-off", "predictedTps", "No drafting", "A JSON extraction", "t/s"),
        _row(bench, results, "json-dflash", "predictedTps", "DFlash", "A JSON extraction", "t/s"),
    ]
    search = [_row(bench, results, f"{kind}-{c}", "extra.itemsPerSecond", chip, title, "a second")
              for kind, title in (("embed", "Embeddings, bge-small"), ("rerank", "Reranking, jina-reranker-tiny"))
              for c, chip in CHIPS]
    charts = [
        _chart("Reading a prompt", "About 2,000 tokens in, tokens a second", chips("promptTps", "t/s"), "t/s"),
        _chart("Writing a reply", "Up to 128 tokens out, tokens a second", chips("predictedTps", "t/s"), "t/s"),
        _chart("Six models, writing", "512 tokens in, up to 64 out, tokens a second", ladder_rows, "t/s"),
        _chart("Drafting, Qwen3.5 4B on the NPU", "Tokens a second written, one run each", drafting, "t/s"),
        _chart("Search on each chip", "Items a second", search, "a second"),
    ]
    return ('<div class="charts">' + "\n".join(charts) +
            '<p class="chart-note">Each bar is the median; the thin line spans the lowest and highest rounds. '
            "Every number is also in the tables below.</p></div>")
