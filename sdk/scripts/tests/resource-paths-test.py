#!/usr/bin/env python3
"""Every resource the SDK and the demo load by name is named from the root (F213).

`Class.getResource("name")` resolves a name relative to the class's package. An app that minifies with R8 may move the
class to another package (the demo's release build moves it to none), while the resource file stays where it was, so
the lookup finds nothing. A name that starts with "/" is resolved from the root, wherever the class goes.

usage: python3 sdk/scripts/tests/resource-paths-test.py
"""
import re
import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
# getResource("…") or getResourceAsStream("…"), also through a constant: the argument's first token
LOOKUP = re.compile(r"\bgetResource(?:AsStream)?\(\s*([^)\s,]+)")
CONSTANT = re.compile(r'\b(?:const\s+)?val\s+(\w+)\s*(?::\s*String)?\s*=\s*"([^"]*)"')


def sources():
    names = subprocess.check_output(
        ["git", "-C", str(ROOT), "ls-files", "sdk/*/src/main/*.kt", "demo/*/src/main/*.kt"], text=True
    ).split()
    return [ROOT / n for n in names if "third_party" not in n]


def relative_lookups(text):
    """The lookups in [text] whose name, written or through a constant in the same file, doesn't start at the root."""
    constants = dict(CONSTANT.findall(text))
    found = []
    for match in LOOKUP.finditer(text):
        arg = match.group(1)
        name = arg.strip('"') if arg.startswith('"') else constants.get(arg)
        if name is None or not name.startswith("/"):
            found.append(arg)
    return found


class ResourcePaths(unittest.TestCase):
    def test_the_check_sees_a_relative_name(self):
        self.assertEqual(['"pair.html"'], relative_lookups('x.getResourceAsStream("pair.html")'))
        self.assertEqual(["PAGE"], relative_lookups('const val PAGE = "pair.html"\nx.getResourceAsStream(PAGE)'))
        self.assertEqual([], relative_lookups('const val PAGE = "/a/pair.html"\nx.getResourceAsStream(PAGE)'))

    def test_every_lookup_is_from_the_root(self):
        bad = []
        for path in sources():
            for arg in relative_lookups(path.read_text(encoding="utf-8")):
                bad.append(f"{path.relative_to(ROOT)}: {arg}")
        self.assertEqual([], bad, "a resource named relative to its class's package is lost when R8 moves the class")


if __name__ == "__main__":
    unittest.main()
