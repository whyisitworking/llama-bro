#!/usr/bin/env python3
"""A version's GitHub release page, built from its section of docs/release-notes.md.

    release-page.py VERSION [NOTES_FILE]      prints the page; exits 1 when the section is missing or empty

GitHub renders a release's body with every line break kept, so the notes' 120-column wrapping would break each
sentence mid-line. The page therefore has one line per paragraph and per list item. `D<n>` and `F<n>` become links
to their entries, relative links become absolute, and a footer says how to install the SDK and the demo.
The release workflow calls this; `tests/release-page-test.py` checks it.
"""
import os
import pathlib
import posixpath
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
REPO = os.environ.get("GITHUB_REPOSITORY", "whyisitworking/llama-bro")
BLOB = f"https://github.com/{REPO}/blob/main"
REGISTERS = {"D": "docs/decisions.md", "F": "docs/research/findings.md"}
PLAY = "https://play.google.com/store/apps/details?id=com.suhel.llamabro.demo"

FENCE = re.compile(r"^\s*```")
ITEM = re.compile(r"^\s*([-*]|\d+\.)\s")
ALONE = re.compile(r"^\s*(#|\|)")  # a heading or a table row is a line of its own
# text that must stay as written: code spans and links that already point somewhere
KEEP = re.compile(r"(`[^`]*`|\[[^\]]*\]\([^)]*\))")
LINK = re.compile(r"\[([^\]]*)\]\(([^)]*)\)")
ENTRY = re.compile(r"\b([DF])(\d+)\b")


def section(notes: str, version: str) -> list[str]:
    """The lines under `## VERSION`, up to the next section."""
    lines, on = [], False
    for line in notes.splitlines():
        if line == f"## {version}":
            on = True
        elif on and line.startswith("## "):
            break
        elif on:
            lines.append(line)
    return lines


def unwrap(lines: list[str]) -> list[str]:
    """One line for each paragraph and list item; code blocks, headings and tables as written."""
    out, fenced, open_block = [], False, False
    for line in lines:
        if FENCE.match(line):
            fenced, open_block = not fenced, False
            out.append(line)
        elif fenced or ALONE.match(line):
            open_block = False
            out.append(line)
        elif not line.strip():
            open_block = False
            out.append("")
        elif ITEM.match(line) or not open_block:
            open_block = True
            out.append(line.rstrip())
        else:
            out[-1] += " " + line.strip()
    return out


def anchors() -> set[str]:
    """The entries that exist, as `d274` or `f235`: only those are linked."""
    found = set()
    for path in REGISTERS.values():
        found |= set(re.findall(r'<a id="([df]\d+)"></a>', (ROOT / path).read_text(encoding="utf-8")))
    return found


def linked(line: str, known: set[str]) -> str:
    """`D<n>` and `F<n>` as links, and relative links as absolute ones; code spans stay as written."""

    def entry(m: re.Match) -> str:
        anchor = m.group(1).lower() + m.group(2)
        return f"[{m.group(0)}]({BLOB}/{REGISTERS[m.group(1)]}#{anchor})" if anchor in known else m.group(0)

    def absolute(m: re.Match) -> str:
        text, target = m.groups()
        if re.match(r"([a-z]+:|#)", target):
            return m.group(0)
        path, _, fragment = target.partition("#")
        url = f"{BLOB}/{posixpath.normpath(posixpath.join('docs', path))}"
        return f"[{text}]({url}{'#' + fragment if fragment else ''})"

    parts = KEEP.split(line)
    for i, part in enumerate(parts):
        if i % 2 == 0:
            parts[i] = ENTRY.sub(entry, part)
        elif part.startswith("["):
            parts[i] = LINK.sub(absolute, part)
    return "".join(parts)


def page(notes: str, version: str) -> str | None:
    lines = section(notes, version)
    while lines and not lines[0].strip():
        lines.pop(0)
    while lines and not lines[-1].strip():
        lines.pop()
    if not lines:
        return None
    known, fenced, body = anchors(), False, []
    for line in unwrap(lines):
        if FENCE.match(line):
            fenced = not fenced
        body.append(line if fenced or FENCE.match(line) else linked(line, known))
    text = "\n".join(body)
    footer = [
        "---",
        "",
        f'**Install:** `implementation("io.github.whyisitworking:llamabro:{version}")` from Maven Central. '
        f"[SDK guide]({BLOB}/sdk/README.md) · [all release notes]({BLOB}/docs/release-notes.md)",
        "",
        f"**Demo app:** [Google Play]({PLAY}), or `llama-bro-demo.apk` under Assets.",
        "",
        f"`D` and `F` numbers link to the project's [decisions]({BLOB}/{REGISTERS['D']}) and "
        f"[findings]({BLOB}/{REGISTERS['F']})."
        + (" Llama Chat is llama-server's own web client in llama.cpp." if "Llama Chat" in text else ""),
    ]
    return text + "\n\n" + "\n".join(footer) + "\n"


def main(argv: list[str]) -> int:
    if len(argv) not in (2, 3):
        print(__doc__, file=sys.stderr)
        return 2
    notes = pathlib.Path(argv[2]) if len(argv) == 3 else ROOT / "docs/release-notes.md"
    built = page(notes.read_text(encoding="utf-8"), argv[1])
    if built is None:
        print(f"release-page: no notes for {argv[1]} in {notes}", file=sys.stderr)
        return 1
    sys.stdout.reconfigure(encoding="utf-8")  # the notes are UTF-8 whatever the runner's locale
    sys.stdout.write(built)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
