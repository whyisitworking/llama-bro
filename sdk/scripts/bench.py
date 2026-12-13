#!/usr/bin/env python3
"""The README's benchmark: merge the phone's lines, draw the charts, check the README's numbers.

  bench.py merge LINES.jsonl... META.json... -o research/bench/results.json
  bench.py charts [research/bench/results.json] -o assets/readme/
  bench.py check-readme README.md [research/bench/results.json]
  bench.py check-images assets/readme/ [research/bench/results.json]

merge takes every .jsonl file as BenchDeviceTest lines (one per arm and round; the phone script adds `restore` and a
`build` field) and every .json file as a META.json from the phone script. Per arm it keeps the rounds with `ok`, and
writes the median and the [min, max] range of each number, `extra` included. It refuses lines or METAs from
different builds (sdkCommit, llamaCppBuild) and names them.

charts writes stats, board (the four charts in one card: the ladder, speed, drafting and waiting times) and tiles
(three questions of one model), each wide and -narrow for a phone, as -light.svg and -dark.svg. The four charts are
drawn only into the board; no page shows one alone. With no results file it draws the same images in the
"awaiting run" state.

check-images draws every chart in memory and exits 1 naming each file in DIR that is missing or differs.

check-readme reads every marker of the form

  <!-- bench:ARM.FIELD -->NUMBER<!-- /bench -->
  <!-- bench:ARM.FIELD/DIVISOR -->NUMBER<!-- /bench -->
  <!-- bench:ARM.FIELD:min -->NUMBER<!-- /bench -->   (or :max, after a divisor if there is one)
  <!-- bench:meta.FIELD -->TEXT<!-- /bench -->

ARM is an arm of results.json (qwen-npu, edit-ngram-mtp, voice, restore, ...); FIELD is a top-level field
(promptTps, predictedTps, loadMs, ...) or extra.NAME (extra.stopMs, extra.firstAudioMs, ...); DIVISOR, a whole
number, converts units (firstAudioMs/1000 for seconds). NUMBER is digits with optional thousands commas and decimals;
its number of decimals is the rounding: the arm's median, divided, rounded to those decimals, must equal it. Without
a results file (before the first run) every marker must hold exactly the placeholder "—". With :min or :max the
number is the arm's lowest or highest round, not its median.

meta.FIELD is the run's own detail (sdkCommit, llamaCppBuild, phone, soc, ramGb, android, date), and TEXT is its
exact text; phone and soc are compared with their display name (PHONE_NAMES, SOC_NAMES), else as reported, so the
README names the phone as the charts do. A divisor makes no sense there and is a problem.
"""
import argparse
import json
import os
import re
import statistics
import sys
from pathlib import Path
from xml.sax.saxutils import escape as xml_escape

META_KEYS = ["sdkCommit", "llamaCppBuild", "phone", "soc", "ramGb", "android", "date"]
BUILD_KEYS = ["sdkCommit", "llamaCppBuild"]
MODELS = [("qwen", "Qwen3.5 4B"), ("lfm", "LFM3-Omni 2B")]
CHIPS = [("npu", "NPU"), ("gpu", "GPU"), ("cpu", "CPU")]
# the ladder's models, smallest first: the arm name without its chip, the name, and the size shown under it
LADDER = [("ladder-lfm230m", "LFM2.5", "230M"), ("ladder-qwen08b", "Qwen3.5", "0.8B"), ("ladder-lfm17b", "LFM3", "1.7B"),
          ("ladder-llama3b", "Llama 3.2", "3B"), ("ladder-gemma4b", "Gemma 3", "4B"), ("ladder-qwen4b", "Qwen3.5", "4B")]
BATCHES = [("embed", "bge-small", "embed"), ("rerank", "jina-tiny", "rerank")]
# F163: the C API answered all 76 contract cases exactly as upstream llama-server did. A fixed fact, not a run's result.
CONTRACT_CASES = 76
PLACEHOLDER = "—"
# the names a reader knows, for the model and SoC numbers the phone reports; an unknown one is shown as reported
PHONE_NAMES = {"CPH2649": "OnePlus 13", "CPH2653": "OnePlus 13"}
SOC_NAMES = {"SM8750": "Snapdragon 8 Elite", "SM8650": "Snapdragon 8 Gen 3", "SM8850": "Snapdragon 8 Elite Gen 5"}

FONT = "-apple-system, BlinkMacSystemFont, 'Segoe UI', 'Helvetica Neue', Helvetica, Arial, sans-serif"
# D131's neutral palette; the icon's violet-to-orange (sampled from ic_launcher_foreground) is the one accent
THEMES = {
    "light": {"surface": "#FBFBFC", "edge": "#E3E3E8", "ink": "#1D1D1F", "muted": "#65656A", "bar": "#8E8E93",
              "track": "#E6E6EB", "violet": "#7B44F6", "orange": "#F7883F"},
    "dark": {"surface": "#161618", "edge": "#2C2C2F", "ink": "#E3E3E6", "muted": "#98989D", "bar": "#6E6E73",
             "track": "#222224", "violet": "#8B5CF6", "orange": "#F7883F"},
}
# narrow enough that 17-unit text is 11 CSS px and 15-unit footers 9.9 px in a phone's 343 px README column
WIDTH = 520
PAD = 32


ANSI = re.compile(r"\x1b\[[0-?]*[ -/]*[@-~]")
NOT_XML = re.compile("[^\t\n\r\x20-\ud7ff\ue000-\ufffd\U00010000-\U0010ffff]")


def escape(text):
    """XML-escaped, with `$` kept from the colour tokens' substitution. A phone's error text can hold logcat colour
    codes and control characters, which XML 1.0 forbids: an SVG holding one is a broken image."""
    return xml_escape(NOT_XML.sub("", ANSI.sub("", text))).replace("$", "&#36;")


def fail(message):
    print(f"bench: {message}", file=sys.stderr)
    sys.exit(1)


def scrub(text):
    """Outputs are committed and published: a device serial or the host's home path must never reach them."""
    text = str(text)
    home = str(Path.home())
    if len(home) > 1:
        text = text.replace(home, "~")
    serial = os.environ.get("ANDROID_SERIAL", "")
    return text.replace(serial, "<serial>") if serial else text


# merge


def merge(paths, out):
    lines, metas = [], []
    for path in map(Path, paths):
        if path.suffix == ".jsonl":
            lines += [json.loads(row) for row in path.read_text().splitlines() if row.strip()]
        else:
            metas.append(json.loads(path.read_text()))
    if not lines or not metas:
        fail("merge needs at least one LINES.jsonl and one META.json")
    meta = {key: scrub(metas[0].get(key, "")) for key in META_KEYS}
    meta["date"] = max(m.get("date", "") for m in metas)
    for key in BUILD_KEYS:
        builds = sorted({m.get(key, "") for m in metas} | {ln["build"][key] for ln in lines
                                                           if key in ln.get("build", {})})
        if len(builds) > 1:
            fail(f"mixed builds: {key} is {' and '.join(builds)}; merge one build's run only")
    arms = {}
    for line in lines:
        arms.setdefault(line["arm"], []).append(line)
    results = {"meta": meta, "arms": {name: merge_arm(rows) for name, rows in arms.items()}}
    out = Path(out)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(results, indent=2, ensure_ascii=False) + "\n")
    print(f"merged {len(lines)} lines into {len(arms)} arms")


def merge_arm(rows):
    good = [row for row in rows if row.get("ok")]
    failed = [row for row in rows if not row.get("ok")]
    arm = {"ok": bool(good), "rounds": len(good), "roundsFailed": len(failed)}
    for key in ("model", "device"):
        if any(key in row for row in rows):
            arm[key] = next(row[key] for row in rows if key in row)
    if failed:
        arm["error"] = scrub(failed[0].get("error") or "no reason given")
    # the phone's state as each round started: battery, thermal status, CPU caps (CLAUDE.md, Devices)
    states = sorted(({"round": row["round"], **row["state"]} for row in rows if row.get("state")),
                    key=lambda state: state["round"])
    if states:
        arm["state"] = states
    if good:
        arm["median"], arm["range"] = summarise(good)
        extras = [row.get("extra") or {} for row in good]
        arm["median"]["extra"], arm["range"]["extra"] = summarise(extras)
    return arm


def summarise(rows):
    median, spread = {}, {}
    keys = dict.fromkeys(k for row in rows for k, v in row.items()
                         if isinstance(v, (int, float)) and not isinstance(v, bool) and k != "round")
    for key in keys:
        values = [row[key] for row in rows if isinstance(row.get(key), (int, float))]
        median[key] = statistics.median(values)
        spread[key] = [min(values), max(values)]
    return median, spread


# reading results


def value(results, arm, field, divisor=1, bound=None):
    """The arm's median, or with `bound` ("min" or "max") the lowest or highest of its rounds."""
    entry = (results or {}).get("arms", {}).get(arm, {})
    if not entry.get("ok"):
        return None
    numbers = entry["range" if bound else "median"]
    if field.startswith("extra."):
        numbers, field = numbers.get("extra", {}), field[len("extra."):]
    found = numbers.get(field)
    if bound and found is not None:
        found = found[bound == "max"]
    return None if found is None else found / divisor


def missing_reason(results, arm):
    entry = results["arms"].get(arm)
    if not entry:
        return "not measured in this run"
    return entry.get("error") or "its rounds have no such number"


def number(v, unit=""):
    decimals = 0 if v >= 100 or unit == "ms" else (2 if v < 1 else 1)
    return f"{v:,.{decimals}f}"


# drawing


def text_width(s, size, weight=400):
    """A sans's advance, estimated: no font is embedded, so the layout leaves room for the widest system stacks."""
    em = 0.0
    for ch in s:
        if ch in "il.,:;'|!·":
            em += 0.28
        elif ch == " ":
            em += 0.28
        elif ch in "mwMW—":
            em += 0.86
        elif ch.isdigit():
            em += 0.58
        elif ch.isupper():
            em += 0.68
        else:
            em += 0.54
    return em * size * (1.05 if weight >= 600 else 1.0)


def fit(s, size, width):
    if text_width(s, size) <= width:
        return s
    while s and text_width(s + "…", size) > width:
        s = s[:-1]
    return s.rstrip() + "…"


class Drawing:
    """SVG with colours as $token names, so the light and dark files are one layout with two palettes."""

    def __init__(self):
        self.parts = []

    def text(self, x, y, s, size, colour="ink", weight=400, anchor="start", tail=None):
        """`tail` is (text, colour) or a list of them, drawn after `s` at weight 400."""
        spans = escape(s)
        for part, tone in [tail] if isinstance(tail, tuple) else tail or []:
            # SVG collapses runs of spaces, so a part's leading spaces become a measured gap
            gap = (len(part) - len(part.lstrip(" "))) * 0.28 * size
            dx = f' dx="{gap:g}"' if gap > 0.28 * size else ""
            shown = escape(part.lstrip(" ") if dx else part)
            spans += f'<tspan{dx} fill="${tone}" font-weight="400">{shown}</tspan>'
        attrs = f' font-weight="{weight}"' if weight != 400 else ""
        attrs += f' text-anchor="{anchor}"' if anchor != "start" else ""
        self.parts.append(f'<text x="{x:g}" y="{y:g}" font-size="{size}" fill="${colour}"{attrs}>{spans}</text>')

    def bar(self, x, y, width, thickness, fill, arm=None):
        """A data bar: square at the baseline, a 4 px round at its end."""
        r = 4
        width = max(width, r)
        tag = f' data-arm="{arm}"' if arm else ""
        self.parts.append(
            f'<path{tag} d="M{x:g} {y:g}h{width - r:g}a{r} {r} 0 0 1 {r} {r}v{thickness - 2 * r:g}'
            f'a{r} {r} 0 0 1 -{r} {r}h-{width - r:g}z" fill="{fill}"/>')

    def rect(self, x, y, width, height, fill, rx=0):
        """`fill` is a colour token or a url(#...) paint."""
        paint = fill if fill.startswith("url(") else f"${fill}"
        self.parts.append(f'<rect x="{x:g}" y="{y:g}" width="{width:g}" height="{height:g}" rx="{rx}" fill="{paint}"/>')

    def line(self, x1, y1, x2, y2, colour="edge"):
        self.parts.append(f'<path d="M{x1:g} {y1:g}L{x2:g} {y2:g}" stroke="${colour}" stroke-width="1"/>')

    def place(self, x, y, other):
        """Another drawing's parts at (x, y): one card holding several charts, one palette and one gradient."""
        self.parts.append(f'<g transform="translate({x:g} {y:g})">')
        self.parts.extend(other.parts)
        self.parts.append("</g>")

    def render(self, width, height, title, desc, theme):
        body = "\n".join(self.parts)
        svg = (
            f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {width} {height}" width="{width}" '
            f'height="{height}" role="img" aria-labelledby="title desc" font-family="{FONT}">\n'
            f'<title id="title">{escape(title)}</title>\n<desc id="desc">{escape(desc)}</desc>\n'
            '<defs><linearGradient id="accent" x1="0" y1="0" x2="1" y2="0">'
            '<stop offset="0" stop-color="$violet"/><stop offset="1" stop-color="$orange"/></linearGradient></defs>\n'
            f'<rect x="0.5" y="0.5" width="{width - 1}" height="{height - 1}" rx="16" fill="$surface" '
            'stroke="$edge"/>\n'
            f"{body}\n</svg>\n"
        )
        colours = THEMES[theme]
        return re.sub(r"\$(\w+)", lambda m: colours[m.group(1)], svg)


def header(d, title, subtitle):
    d.text(PAD, PAD + 22, title, 24, weight=600)
    d.text(PAD, PAD + 50, subtitle, 17, "muted")
    return PAD + 84


# off while the board draws its charts: the board has one footer for all of them
FOOTERS = [True]


def footer(d, y, results, notes, method, width=WIDTH):
    y += 4
    for note in notes:
        # a caption, not a log: the whole reason stays in results.json
        d.text(PAD, y + 16, fit(" ".join(ANSI.sub("", note).split()), 15, WIDTH - 2 * PAD), 15, "muted")
        y += 24
    if not FOOTERS[0]:
        return y + 8
    d.line(PAD, y + 8, width - PAD, y + 8)
    if results is None:
        lines = ["Awaiting the benchmark run.", "Every number here comes from one run of the SDK on a phone."]
    else:
        m = results["meta"]
        phone, soc = PHONE_NAMES.get(m["phone"], m["phone"]), SOC_NAMES.get(m["soc"], m["soc"])
        lines = [f"{phone} · {soc} · Android {m['android']} · {m['date']}",
                 f"Llama Bro {m['sdkCommit']} · llama.cpp {m['llamaCppBuild']} · {method}"]
    for i, s in enumerate(lines):
        d.text(PAD, y + 34 + 22 * i, fit(s, 15, width - 2 * PAD), 15, "muted" if i or results else "ink",
               weight=600 if results is None and i == 0 else 400)
    return y + 34 + 22 * (len(lines) - 1) + PAD - 6


def rounds_word(results, arms):
    counts = {results["arms"][a]["rounds"] for a in arms if results["arms"].get(a, {}).get("ok")}
    if not counts:
        return "no rounds"
    if counts == {1}:
        return "one run per arm"
    return f"median of {max(counts)} rounds" if len(counts) == 1 else f"median of up to {max(counts)} rounds"


class Panel:
    """One question of a chart: rows of ("group", name) or (arm, label, value); `best` ("max", "min" or None) picks
    the bar that gets the accent."""

    def __init__(self, title, aside, unit, rows, best=None):
        self.title, self.aside, self.unit, self.rows, self.best = title, aside, unit, rows, best

    def data(self):
        return [r for r in self.rows if r[0] != "group"]

    def name(self, row):
        group = None
        for r in self.rows:
            if r[0] == "group":
                group = r[1]
            if r is row:
                break
        if group:
            return f"{group} on {row[1]}"
        shared = sum(r[0] == row[0] for r in self.data()) > 1
        return self.title if shared else row[1]


def bars(d, y, panels, results, shared=False, width=WIDTH, pad=PAD, gap=16, footnotes=True):
    """Horizontal bars, each value printed at its bar's tip. Each panel has its own scale unless `shared`: two
    measures never share an axis. `width`, `pad` and `gap` (label to bar) are the drawing's, for a column narrower
    than a chart; without `footnotes` a missing arm is said as "did not run" with no mark, for a drawing with no
    footer to hold them. Returns the new y, the footnotes and the description's sentences."""
    rows = [r for p in panels for r in p.data()]
    x0 = pad + max(text_width(r[1], 17) for r in rows) + gap
    tips = {id(r): value_tip(r, p.unit) for p in panels for r in p.data()}
    room = width - pad - x0 - 8 - max(text_width(tips[id(r)][0], 17, 600) + text_width(tips[id(r)][1], 17)
                                      for r in rows)
    every = [r[2] for r in rows if r[2] is not None]
    notes, said, marks = [], [], {}
    for p in panels:
        d.text(pad, y + 18, p.title, 18, weight=600, tail=(f"   {p.aside}", "muted") if p.aside else None)
        if p.aside:
            said.append(f"{p.title}, {p.aside}")
        y += 36
        values = [r[2] for r in p.data() if r[2] is not None]
        top = max((every if shared else values) or [1])
        pick = {"max": max, "min": min}.get(p.best)
        winner = pick(values) if pick and values and results else None
        first = y
        for row in p.rows:
            if row[0] == "group":
                if y > first:
                    d.line(x0 + 0.5, first, x0 + 0.5, y)
                    y += 8
                d.text(pad, y + 19, row[1], 16, "muted", weight=600)
                y += 28
                first = y
                continue
            d.text(pad, y + 21, row[1], 17)
            if results is None:
                d.rect(x0, y + 6, room, 20, "track", rx=4)
                d.text(x0 + room + 8, y + 21, PLACEHOLDER, 17, "muted")
            elif row[2] is None:
                # an arm missing from two panels (its reading and its writing) is one failure, one footnote
                if row[0] not in marks:
                    marks[row[0]] = superscript(len(marks) + 1) if footnotes else ""
                    reason = missing_reason(results, row[0])
                    if footnotes:
                        notes.append(f"{marks[row[0]]} {p.name(row)}: {reason}")
                    said.append(f"{p.name(row)} did not run: {reason}")
                d.text(x0 + 10, y + 21, f"did not run{marks[row[0]]}", 17, "muted")
            else:
                length = max(room * row[2] / top, 6)
                d.bar(x0, y + 6, length, 20, "url(#accent)" if row[2] == winner else "$bar", row[0])
                shown, unit = tips[id(row)]
                d.text(x0 + length + 8, y + 21, shown, 17, weight=600, tail=(unit, "muted"))
                said.append(f"{p.name(row)} {shown}{unit}")
            y += 32
        d.line(x0 + 0.5, first, x0 + 0.5, y)
        y += 20
    return y, notes, said


def value_tip(row, unit):
    """The value and its unit, as printed at the bar's tip."""
    if row[2] is None:
        return PLACEHOLDER, ""
    return number(row[2], unit), f" {unit}"


def superscript(n):
    return "".join("⁰¹²³⁴⁵⁶⁷⁸⁹"[int(c)] for c in str(n))


def chip_rows(results, field, divisor=1):
    rows = []
    for prefix, name in MODELS:
        rows.append(("group", name))
        for chip, label in CHIPS:
            rows.append((f"{prefix}-{chip}", label, value(results, f"{prefix}-{chip}", field, divisor)))
    return rows


def bar_chart(results, title, subtitle, about, panels, shared=False):
    d = Drawing()
    y, notes, said = bars(d, header(d, title, subtitle), panels, results, shared)
    arms = [r[0] for p in panels for r in p.data()]
    height = footer(d, y, results, notes, results and rounds_word(results, arms))
    return d, height, title, f"{about} " + ("; ".join(said) + "." if said else "Awaiting the benchmark run.")


def chart_speed(results):
    return bar_chart(results, "Speed on each chip", "Tokens per second, more is better",
                     "Prompt reading and reply writing speed of Qwen3.5 4B and LFM3-Omni 2B on the NPU, GPU and CPU.",
                     [Panel("Reading the prompt", "about 2,000 tokens", "t/s", chip_rows(results, "promptTps"), "max"),
                      Panel("Writing the reply", "up to 128 tokens", "t/s", chip_rows(results, "predictedTps"), "max")])


def chart_drafting(results):
    def panel(title, plain, drafted, how):
        without, faster = value(results, plain, "predictedTps"), value(results, drafted, "predictedTps")
        # the speed-up heads the panel: a phone-width chart has no room for it beside the bar
        if not (without and faster):
            aside = f"with {how}"
        elif faster >= without * 1.05:
            aside = f"{faster / without:.1f}× faster with {how}"
        elif faster <= without * 0.95:
            # a drafter that loses is a result too, said as plainly as a win
            aside = f"{without / faster:.1f}× slower with {how}"
        else:
            aside = f"no faster with {how}"
        return Panel(title, aside, "t/s", [(plain, "Without", without), (drafted, "Drafted", faster)])

    panels = [panel("JSON extraction", "json-off", "json-dflash", "DFlash"),
              panel("Code edit", "edit-off", "edit-ngram-mtp", "n-gram and MTP")]
    # one scale for both: the same measure, so the accent goes to the fastest bar of the chart
    fastest = max((r[2] for p in panels for r in p.data() if r[2] is not None), default=None)
    for p in panels:
        p.best = "max" if any(r[2] == fastest for r in p.data()) else None
    return bar_chart(results, "Drafting", "Qwen3.5 4B on the NPU, writing tokens per second",
                     "Reply writing speed with and without drafting.", panels, shared=True)


def chart_latency(results):
    return bar_chart(
        results, "Waiting times", "Less is better",
        "Model load time per chip, the time to stop a reply, to the first spoken audio, and to come back to a chat.",
        # one accent, on the SDK's own answer to waiting: restoring a saved slot instead of reading the chat again
        [Panel("Loading the model", "", "s", chip_rows(results, "loadMs", 1000)),
         Panel("Stopping and speaking", "", "ms", [("stop", "Stop a reply", value(results, "stop", "extra.stopMs")),
                                                   ("voice", "First spoken audio",
                                                    value(results, "voice", "extra.firstAudioMs"))]),
         Panel("Back to a 3,000-token chat", "", "s",
               [("restore", "Read it again", value(results, "restore", "extra.readAgainMs", 1000)),
                ("restore", "Restore its slot", value(results, "restore", "extra.restoreMs", 1000))], "min")])


def grid(d, y, title, aside, rows, results, marks, notes, said, unit):
    """A table of chips: one row per model, a column per chip, each cell its number over a thin bar on the section's
    one scale; the fastest chip of a row gets the accent. `rows` is (prefix, name, sub) and the arms are
    PREFIX-CHIP."""
    label_w = max(text_width(f"{name} {sub}", 17) for _, name, sub in rows) + 16
    x0 = PAD + label_w
    cell = (WIDTH - PAD - x0) / len(CHIPS)
    d.text(PAD, y + 18, title, 18, weight=600, tail=(f"   {aside}", "muted"))
    said.append(f"{title}, {aside}")
    y += 40
    for i, (_, chip) in enumerate(CHIPS):
        d.text(x0 + i * cell, y + 14, chip, 16, "muted", weight=600)
    y += 26
    values = {(p, c): value(results, f"{p}-{c}", unit[1]) for p, _, _ in rows for c, _ in CHIPS}
    top = max([v for v in values.values() if v is not None] or [1])
    for prefix, name, sub in rows:
        d.line(PAD, y + 0.5, WIDTH - PAD, y + 0.5)
        d.text(PAD, y + 26, name, 17, weight=600, tail=(f" {sub}", "muted"))
        row = [values[(prefix, c)] for c, _ in CHIPS]
        best = max([v for v in row if v is not None], default=None)
        for i, (chip, label) in enumerate(CHIPS):
            x, v, arm = x0 + i * cell, values[(prefix, chip)], f"{prefix}-{chip}"
            if results is None:
                d.text(x, y + 24, PLACEHOLDER, 17, "muted")
                d.rect(x, y + 32, cell - 16, 5, "track", rx=2)
            elif v is None:
                if arm not in marks:
                    marks[arm] = superscript(len(marks) + 1)
                    reason = missing_reason(results, arm)
                    notes.append(f"{marks[arm]} {name} {sub} on {label}: {reason}")
                    said.append(f"{name} {sub} on {label} did not run: {reason}")
                d.text(x, y + 24, f"—{marks[arm]}", 17, "muted")
            else:
                shown = number(v)
                d.text(x, y + 24, shown, 17, weight=600)
                d.rect(x, y + 32, cell - 16, 5, "track", rx=2)
                d.rect(x, y + 32, max((cell - 16) * v / top, 4), 5, "url(#accent)" if v == best else "bar", rx=2)
                said.append(f"{name} {sub} on {label} {shown} {unit[0]}")
        y += 46
    d.line(PAD, y + 0.5, WIDTH - PAD, y + 0.5)
    return y + 28


def chart_ladder(results):
    d = Drawing()
    y = header(d, "Every size, every chip", "Six models from 230M to 4B, tokens per second")
    marks, notes, said = {}, [], []
    y = grid(d, y, "Writing", "up to 64 tokens", LADDER, results, marks, notes, said, ("t/s", "predictedTps"))
    y = grid(d, y, "Reading", "512-token prompt", LADDER, results, marks, notes, said, ("t/s", "promptTps"))
    y = grid(d, y, "Search models", "sentences per second", BATCHES, results, marks, notes, said,
             ("sentences/s", "extra.itemsPerSecond"))
    arms = [f"{p}-{c}" for p, _, _ in LADDER + BATCHES for c, _ in CHIPS]
    height = footer(d, y - 20, results, notes, results and rounds_word(results, arms))
    about = "Reply and prompt speed of six models on the NPU, GPU and CPU, and embedding and rerank throughput. "
    return d, height, "Every size, every chip", about + ("; ".join(said) + "." if results else
                                                         "Awaiting the benchmark run.")


BOARD_ARMS = [f"{p}-{c}" for p, _ in MODELS for c, _ in CHIPS] + [f"{p}-{c}" for p, _, _ in LADDER + BATCHES
                                                                   for c, _ in CHIPS] + \
    ["json-off", "json-dflash", "edit-off", "edit-ngram-mtp", "stop", "voice", "restore"]


def chart_board(results, columns=2):
    """The four charts as one card with one footer: two columns for a wide README, one for a phone, where a second
    column's text would be too small to read. The columns are split where their heights come out closest."""
    FOOTERS[0] = False
    try:
        charts = [draw(results)[:4] for draw in (chart_ladder, chart_speed, chart_drafting, chart_latency)]
    finally:
        FOOTERS[0] = True
    if columns == 1:
        stacks = [charts]
    else:
        # the ladder heads the first column; the rest keep their order, split to even the columns' heights
        rest = charts[1:]
        splits = [([charts[0]] + [c for i, c in enumerate(rest) if i in left],
                   [c for i, c in enumerate(rest) if i not in left])
                  for left in ({0}, {1}, {2}, {0, 1}, {0, 2}, {1, 2})]
        stacks = min(splits, key=lambda s: abs(sum(c[1] for c in s[0]) - sum(c[1] for c in s[1])))
    d = Drawing()
    width = WIDTH * len(stacks)
    bottom = 0
    for col, stack in enumerate(stacks):
        y = 0
        for chart, height, _, _ in stack:
            # each chart opens with its own title, which separates it from the one above
            d.place(col * WIDTH, y, chart)
            y += height
        bottom = max(bottom, y)
    for col in range(1, len(stacks)):
        d.line(col * WIDTH + 0.5, PAD, col * WIDTH + 0.5, bottom - PAD)
    height = footer(d, bottom - 8, results, [], results and rounds_word(results, BOARD_ARMS), width)
    desc = " ".join(c[3] for c in charts)
    return d, height, "Llama Bro's benchmark", desc, width


def chart_stats(results, columns=4):
    """The headline numbers, one for each thing a chat does (D277): a 1x4 strip for wide screens, or 2x2 for a
    phone, where a strip's labels would be too small to read. Under them, the phone they were measured on."""
    d = Drawing()
    accent = "contract"  # the one claim that is Llama Bro's own (F163)
    # at 800 a wide number ends as far before the next divider as its tile starts after its own
    width, rows = (800, 1) if columns == 4 else (480, 2)
    tile_h, row_gap = 104, 44
    bottom = PAD + rows * tile_h + (rows - 1) * row_gap
    drafted = value(results, "edit-ngram-mtp", "predictedTps")
    tiles = [("qwen-npu", value(results, "qwen-npu", "promptTps"), "t/s", "Reads", "Qwen3.5 4B, NPU"),
             # the drafted code edit is a best case, so it sits under the plain reply speed and is not a headline
             ("qwen-npu", value(results, "qwen-npu", "predictedTps"), "t/s", "Writes",
              f"{PLACEHOLDER if drafted is None else number(drafted, 't/s')} with drafting"),
             ("voice", value(results, "voice", "extra.firstAudioMs", 1000), "s", "Starts speaking", "LFM3-Omni 2B"),
             ("contract", CONTRACT_CASES, f"of {CONTRACT_CASES}", "Matches upstream", "llama-server tests")]
    column = (width - 2 * PAD) / columns
    said = []
    for i, (arm, v, unit, label, sub) in enumerate(tiles):
        col, top = i % columns, PAD + (i // columns) * (tile_h + row_gap)
        x = PAD + col * column + (24 if col else 0)
        if col:
            d.line(PAD + col * column + 0.5, top, PAD + col * column + 0.5, top + tile_h)
        if i >= columns and col == 0:
            d.line(PAD, top - row_gap // 2 + 0.5, width - PAD, top - row_gap // 2 + 0.5)
        shown = PLACEHOLDER if v is None else (str(v) if arm == "contract" else number(v, unit))
        d.text(x, top + 44, shown, 44, weight=600, tail=(f" {unit}", "muted") if v is not None else None)
        if v is None:
            d.text(x + text_width(shown, 44) + 10, top + 38, "awaiting", 16, "muted")
        if arm == accent and results:  # no accent while the measured tiles beside it await the run
            d.rect(x, top + 58, text_width(shown, 44), 4, "url(#accent)", rx=2)
        d.text(x, top + 82, label, 16, weight=600)
        d.text(x, top + 104, sub, 16, "muted")
        said.append(f"{label} ({sub}): {shown} {unit}")
    about = ("Awaiting the benchmark run. " if results is None else "") + \
        f"{CONTRACT_CASES} of {CONTRACT_CASES} contract cases identical to upstream llama-server (F163). "
    height = bottom + PAD
    if results:
        m = results["meta"]
        device = " · ".join(filter(None, [PHONE_NAMES.get(m["phone"], m["phone"]), SOC_NAMES.get(m["soc"], m["soc"]),
                                          m.get("ramGb") and f"{m['ramGb']} GB RAM"]))
        # the rule sits as far under the tiles as the rule between a phone's two rows
        rule = bottom + row_gap // 2
        d.line(PAD, rule + 0.5, width - PAD, rule + 0.5)
        d.text(width / 2, rule + 31, device, 15, "muted", anchor="middle")
        height = rule + 58
        said.append(f"Measured on: {device}")
    return d, height, "Llama Bro at a glance", about + "; ".join(said) + ".", width


TILE_PAD = 16  # a wide tile's side margin
TILE_GAP = 8  # and its gap from a three-letter label to the bars


def chart_tiles(results, columns=3):
    """Three questions of Qwen3.5 4B, each panel on its own scale with the accent on its fastest bar: side by side
    for a wide README, stacked for a phone. No header or footer: the README's sentence above and table below
    carry them."""
    chips = [("npu", "NPU"), ("gpu", "GPU"), ("cpu", "CPU")]
    panels = [Panel("Reading a prompt", "", "t/s", [(f"qwen-{c}", label, value(results, f"qwen-{c}", "promptTps"))
                                                    for c, label in chips], "max"),
              Panel("Writing a reply", "", "t/s", [(f"qwen-{c}", label, value(results, f"qwen-{c}", "predictedTps"))
                                                   for c, label in chips], "max"),
              Panel("Drafting a code edit", "", "t/s",
                    [("edit-ngram-mtp", "On", value(results, "edit-ngram-mtp", "predictedTps")),
                     ("edit-off", "Off", value(results, "edit-off", "predictedTps"))], "max")]
    d = Drawing()
    if columns == 1:
        width = WIDTH
        y = bars(d, PAD - 4, panels, results, footnotes=False)[0]
        height = y - 20 + PAD
    else:
        width = 760
        column, bottoms = width / len(panels), []
        for i, panel in enumerate(panels):
            part = Drawing()
            # a third of the card is narrow: the margins give way to the bars
            bottoms.append(bars(part, PAD - 4, [panel], results, width=column, pad=TILE_PAD, gap=TILE_GAP,
                              footnotes=False)[0] - 20)
            d.place(i * column, 0, part)
        height = max(bottoms) + PAD
        for i in range(1, len(panels)):
            d.line(i * column + 0.5, PAD, i * column + 0.5, max(bottoms))
    # the rows repeat across panels (NPU reads and NPU writes), so each value is said under its panel's title
    said = [f"{p.title}: " + ", ".join(f"{r[1]} " + (f"did not run: {missing_reason(results, r[0])}" if r[2] is None
                                                      else "".join(value_tip(r, p.unit))) for r in p.data())
            for p in panels if results]
    about = ("Qwen3.5 4B: prompt reading and reply writing speed on the NPU, GPU and CPU, and code-edit drafting "
             "with and without speculation. ")
    return d, height, "Qwen3.5 4B on the phone", about + ("; ".join(said) + "." if results else
                                                        "Awaiting the benchmark run."), width


def rendered_images(results_path):
    """Every image as (file name, SVG text); `charts` writes them and `check-images` compares against them."""
    results = json.loads(Path(results_path).read_text()) if results_path else None
    images = (("stats", chart_stats), ("stats-narrow", lambda r: chart_stats(r, columns=2)),
              ("board", chart_board), ("board-narrow", lambda r: chart_board(r, 1)),
              ("tiles", chart_tiles), ("tiles-narrow", lambda r: chart_tiles(r, columns=1)))
    for name, draw in images:
        d, height, title, desc, *width = draw(results)
        for theme in THEMES:
            yield f"{name}-{theme}.svg", d.render((width or [WIDTH])[0], height, title, desc, theme)


def charts(results_path, out):
    out = Path(out)
    out.mkdir(parents=True, exist_ok=True)
    count = 0
    for filename, text in rendered_images(results_path):
        (out / filename).write_text(text)
        count += 1
    print(f"wrote {count} images" + ("" if results_path else ", awaiting the run"))


def check_images(directory, results_path):
    """Only the images bench.py draws are compared; other files in the folder (the demo's WebPs) are not its business."""
    directory = Path(directory)
    count = problems = 0
    for filename, text in rendered_images(results_path):
        count += 1
        path = directory / filename
        if not path.exists() or path.read_text() != text:
            problems += 1
            what = "is missing" if not path.exists() else "differs from the results"
            print(f"check-images: {directory.as_posix()}/{filename} {what}; run bench.py charts", file=sys.stderr)
    if problems:
        sys.exit(1)
    print(f"check-images: {count} images match")


# check-readme

MARKER = re.compile(r"<!--\s*bench:([\w-]+)\.((?:extra\.)?\w+)(?:/(\d+))?(?::(min|max))?\s*-->(.*?)<!--\s*/bench\s*-->",
                    re.S)
NUMBER = re.compile(r"\d{1,3}(?:,\d{3})+(?:\.\d+)?|\d+(?:\.\d+)?")


def check_readme(readme, results_path):
    text = Path(readme).read_text()
    results = json.loads(Path(results_path).read_text()) if results_path else None
    markers = list(MARKER.finditer(text))
    problems = []
    if len(markers) != text.count("<!-- bench:"):
        problems.append("a bench: marker is malformed or has no <!-- /bench -->")
    for m in markers:
        arm, field, divisor, bound, shown = m.groups()
        divisor, shown = int(divisor or 1), shown.strip()
        name = f"{arm}.{field}" + (f"/{divisor}" if divisor != 1 else "") + (f":{bound}" if bound else "")
        if results is None:
            if shown != PLACEHOLDER:
                problems.append(f"{name} holds {shown!r}; before the run it must hold {PLACEHOLDER!r}")
            continue
        if arm == "meta":
            detail = results["meta"].get(field) if field in META_KEYS else None
            if divisor != 1 or bound:
                problems.append(f"{name}: a run detail has no divisor and no range")
            elif not detail:
                problems.append(f"{name}: the results have no such detail")
            else:
                expected = {"phone": PHONE_NAMES, "soc": SOC_NAMES}.get(field, {}).get(detail, detail)
                if shown != expected:
                    problems.append(f"{name} says {shown}, the results say {expected}")
            continue
        v = value(results, arm, field, divisor, bound)
        if v is None:
            problems.append(f"{name}: the results have no such number")
        elif not NUMBER.fullmatch(shown):
            problems.append(f"{name} holds {shown!r}, not a number (results: {v:g})")
        else:
            decimals = len(shown.partition(".")[2])
            expected = f"{v:,.{decimals}f}"
            if shown.replace(",", "") != expected.replace(",", ""):
                problems.append(f"{name} says {shown}, the results say {expected}")
    for problem in problems:
        print(f"check-readme: {problem}", file=sys.stderr)
    if problems:
        sys.exit(1)
    print(f"check-readme: {len(markers)} numbers match" + ("" if results else " (awaiting the run)"))


def main():
    parser = argparse.ArgumentParser(prog="bench.py", description=__doc__,
                                     formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    m = commands.add_parser("merge", help="LINES.jsonl and META.json files into one results.json")
    m.add_argument("inputs", nargs="+")
    m.add_argument("-o", "--out", required=True)
    c = commands.add_parser("charts", help="the README's SVGs, light and dark; awaiting the run without results")
    c.add_argument("results", nargs="?")
    c.add_argument("-o", "--out", required=True)
    r = commands.add_parser("check-readme", help="every bench: marker against the results (see above)")
    r.add_argument("readme")
    r.add_argument("results", nargs="?")
    i = commands.add_parser("check-images", help="every image bench.py draws, committed in DIR, against the results")
    i.add_argument("directory")
    i.add_argument("results", nargs="?")
    args = parser.parse_args()
    if args.command == "merge":
        merge(args.inputs, args.out)
    elif args.command == "charts":
        charts(args.results, args.out)
    elif args.command == "check-images":
        check_images(args.directory, args.results)
    else:
        check_readme(args.readme, args.results)


if __name__ == "__main__":
    main()
