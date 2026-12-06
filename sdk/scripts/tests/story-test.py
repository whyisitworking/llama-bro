#!/usr/bin/env python3
"""story.py: the story strip's four images, their dot limit and the committed-images check, with no phone.

usage: python3 sdk/scripts/tests/story-test.py
"""
import json
import subprocess
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
STORY = HERE.parent / "story.py"
DOTS = HERE.parent / "story.json"
SVG = "{http://www.w3.org/2000/svg}"
IMAGES = ["story-light", "story-dark", "story-narrow-light", "story-narrow-dark"]
# a phone's README column, and the smallest text that reads there (bench-test.py)
PHONE_WIDTH = 343


def story(*args):
    return subprocess.run([sys.executable, str(STORY), *map(str, args)], capture_output=True, text=True)


def texts(path):
    root = ET.parse(path).getroot()
    return root, [("".join(t.itertext()), t) for t in root.iter(SVG + "text")]


class StoryTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = Path(tempfile.mkdtemp())
        run = story("draw", "-o", cls.tmp)
        assert run.returncode == 0, run.stderr
        cls.dots = json.loads(DOTS.read_text())

    def test_images_parse_and_hold_every_dot(self):
        for name in IMAGES:
            _, found = texts(self.tmp / f"{name}.svg")
            shown = [s for s, _ in found]
            for dot in self.dots:
                self.assertIn(dot["when"], shown, name)
                self.assertIn(dot["what"], shown, name)

    def test_more_than_six_dots_fail(self):
        many = self.tmp / "seven.json"
        many.write_text(json.dumps([{"when": str(i), "what": "x"} for i in range(7)]))
        for command in (("draw", "-o", self.tmp / "out"), ("check", self.tmp)):
            run = story(*command, "--data", many)
            self.assertEqual(run.returncode, 1, command)
            self.assertIn("story.py: at most six dots, found 7", run.stderr)

    def test_narrow_text_reads_on_a_phone(self):
        for name in IMAGES[2:]:
            root, found = texts(self.tmp / f"{name}.svg")
            scale = PHONE_WIDTH / int(root.get("viewBox").split()[2])
            for s, t in found:
                self.assertGreaterEqual(float(t.get("font-size")) * scale, 10, f"{name}: {s}")

    def test_text_stays_inside_and_neighbours_do_not_overlap(self):
        from bench import text_width
        for name in IMAGES[:2]:
            root, found = texts(self.tmp / f"{name}.svg")
            width = int(root.get("viewBox").split()[2])
            for row_y in {t.get("y") for _, t in found}:
                spans = []
                for s, t in found:
                    if t.get("y") != row_y:
                        continue
                    w = text_width(s, float(t.get("font-size")), int(t.get("font-weight", 400)))
                    x = float(t.get("x")) - w / 2  # every wide label is centred on its dot
                    self.assertEqual(t.get("text-anchor"), "middle")
                    self.assertGreaterEqual(x, 0, s)
                    self.assertLessEqual(x + w, width, s)
                    spans.append((x, x + w, s))
                spans.sort()
                for (_, end, a), (start, _, b) in zip(spans, spans[1:]):
                    self.assertLess(end, start, f"{a!r} overlaps {b!r} in {name}")

    def test_dots_are_evenly_spaced(self):
        for name in IMAGES:
            root, _ = texts(self.tmp / f"{name}.svg")
            dots = [r for r in root.iter(SVG + "rect") if float(r.get("rx")) == 6]
            self.assertEqual(len(dots), len(self.dots), name)
            axis = "y" if "narrow" in name else "x"
            at = [float(r.get(axis)) for r in dots]
            steps = {round(b - a, 3) for a, b in zip(at, at[1:])}
            self.assertEqual(len(steps), 1, f"{name}: {steps}")

    def test_check_passes_then_fails_on_an_edited_file(self):
        ok = story("check", self.tmp)
        self.assertEqual(ok.returncode, 0, ok.stderr)
        self.assertIn("4 images match", ok.stdout)
        edited = Path(tempfile.mkdtemp())
        for name in IMAGES:
            (edited / f"{name}.svg").write_text((self.tmp / f"{name}.svg").read_text())
        (edited / "story-dark.svg").write_text((edited / "story-dark.svg").read_text() + " ")
        (edited / "story-narrow-light.svg").unlink()
        bad = story("check", edited)
        self.assertEqual(bad.returncode, 1)
        self.assertIn("story-dark.svg differs", bad.stderr)
        self.assertIn("story-narrow-light.svg is missing", bad.stderr)


if __name__ == "__main__":
    unittest.main()
