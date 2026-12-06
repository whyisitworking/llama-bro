#!/usr/bin/env python3
"""The README's story strip: a thin line of dated dots, drawn from story.json, in light and dark, wide and narrow.

usage:
  story.py draw [-o DIR] [--data FILE]    write story{,-narrow}-{light,dark}.svg (default DIR: assets/readme)
  story.py check DIR [--data FILE]        the committed images in DIR against what draw would write

story.json is a list of {"when", "what"}; a new dot is one line, at most six. A dot without a date carries the words
the timeline uses ("later that year"). Dots only for turning points, never for releases (docs/design/readme.md).
"""
import argparse
import json
import sys
from pathlib import Path

from bench import THEMES, WIDTH, PAD, Drawing, text_width

HERE = Path(__file__).resolve().parent
MAX_DOTS = 6
WIDE = 760
DOT = 12  # diameter
TEXT = 16  # 10.6 CSS px at a phone's 343 px column in the narrow image, 16 in the wide one
WIDE_HEIGHT = 112
ROW = 56  # the narrow image's distance between dots


def fail(message):
    print(f"story.py: {message}", file=sys.stderr)
    sys.exit(1)


def load(path):
    dots = json.loads(Path(path).read_text())
    if len(dots) > MAX_DOTS:
        fail(f"at most six dots, found {len(dots)}")
    return dots


def label(d, x, y, s, colour, weight, anchor):
    d.text(x, y, s, TEXT, colour, weight=weight, anchor=anchor)


def ring(d, x, y):
    """A dot is a rounded square: the drawing has no circle, and the ring lets the line pass behind it."""
    d.rect(x - DOT / 2, y - DOT / 2, DOT, DOT, "ink", rx=DOT / 2)
    d.rect(x - DOT / 2 + 2, y - DOT / 2 + 2, DOT - 4, DOT - 4, "surface", rx=DOT / 2 - 2)


def wide(dots):
    d = Drawing()
    # centred labels need half the widest one between the image's edge and the first dot
    edge = PAD + max(text_width(s, TEXT, 600) for dot in dots[:1] + dots[-1:] for s in dot.values()) / 2
    step = (WIDE - 2 * edge) / (len(dots) - 1) if len(dots) > 1 else 0
    mid = WIDE_HEIGHT / 2
    d.rect(edge, mid - 1, WIDE - 2 * edge, 2, "url(#accent)", rx=1)
    for i, dot in enumerate(dots):
        x = edge + i * step if len(dots) > 1 else WIDE / 2
        ring(d, x, mid)
        label(d, x, mid - 18, dot["when"], "muted", 400, "middle")
        label(d, x, mid + 32, dot["what"], "ink", 600, "middle")
    return d, WIDE, WIDE_HEIGHT


def narrow(dots):
    d = Drawing()
    line_x = PAD + DOT / 2
    top = PAD
    height = 2 * PAD + ROW * (len(dots) - 1)
    d.rect(line_x - 1, top, 2, ROW * (len(dots) - 1), "url(#accent)", rx=1)
    for i, dot in enumerate(dots):
        y = top + i * ROW
        ring(d, line_x, y)
        text_x = PAD + DOT + 16
        label(d, text_x, y - 4, dot["when"], "muted", 400, "start")
        label(d, text_x, y + 16, dot["what"], "ink", 600, "start")
    return d, WIDTH, height


def rendered_images(data):
    dots = load(data)
    summary = "; ".join(f'{dot["when"]}: {dot["what"]}' for dot in dots)
    for name, draw in (("story", wide), ("story-narrow", narrow)):
        d, width, height = draw(dots)
        for theme in THEMES:
            yield f"{name}-{theme}.svg", d.render(width, height, "Story timeline", summary, theme)


def draw_images(data, out):
    out = Path(out)
    out.mkdir(parents=True, exist_ok=True)
    count = 0
    for filename, text in rendered_images(data):
        (out / filename).write_text(text)
        count += 1
    print(f"wrote {count} images")


def check_images(directory, data):
    directory = Path(directory)
    count = problems = 0
    for filename, text in rendered_images(data):
        count += 1
        path = directory / filename
        if not path.exists() or path.read_text() != text:
            problems += 1
            what = "is missing" if not path.exists() else "differs from story.json"
            print(f"story.py: {directory.as_posix()}/{filename} {what}; run story.py draw", file=sys.stderr)
    if problems:
        sys.exit(1)
    print(f"story.py: {count} images match")


def main():
    parser = argparse.ArgumentParser(prog="story.py", description=__doc__,
                                     formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    w = commands.add_parser("draw", help="write the four images")
    w.add_argument("-o", "--out", default=str(HERE.parent.parent / "assets" / "readme"))
    c = commands.add_parser("check", help="the committed images in DIR against story.json")
    c.add_argument("directory")
    for p in (w, c):
        p.add_argument("--data", default=str(HERE / "story.json"))
    args = parser.parse_args()
    if args.command == "draw":
        draw_images(args.data, args.out)
    else:
        check_images(args.directory, args.data)


if __name__ == "__main__":
    main()
