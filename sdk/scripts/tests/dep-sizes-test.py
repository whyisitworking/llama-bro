#!/usr/bin/env python3
"""dep-sizes.py: the release-AAR measurement and the README's size markers, against small zips built here, no Gradle.

usage: python3 sdk/scripts/tests/dep-sizes-test.py
"""
import os
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
SCRIPT = HERE.parent / "dep-sizes.py"


def dep_sizes(*args):
    return subprocess.run([sys.executable, str(SCRIPT), *map(str, args)], capture_output=True, text=True)


def make_aar(sdk, module, entries):
    """A release AAR is a zip; random bytes do not compress, so the file's size tracks the entries' sizes."""
    path = Path(sdk) / module / "build" / "outputs" / "aar" / f"{module}-release.aar"
    path.parent.mkdir(parents=True)
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as z:
        for name, size in entries.items():
            z.writestr(name, os.urandom(size))
    return path


class DepSizesTest(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp())
        self.sdk = self.tmp / "sdk"
        # about 1.3 MB with two entries, and about 40 KB with one: both sides of the one-decimal rule
        self.big = make_aar(self.sdk, "llamabro", {"classes.jar": 1_000_000, "jni/libx.so": 300_000})
        self.small = make_aar(self.sdk, "llamabro-hub", {"classes.jar": 40_000})
        self.big_mb = self.big.stat().st_size / 1_000_000
        self.readme = self.tmp / "README.md"

    def readme_with(self, text):
        self.readme.write_text(text)
        return dep_sizes("check", self.readme, self.sdk)

    def test_measure_prints_each_built_module_in_readme_order(self):
        run = dep_sizes("measure", self.sdk)
        self.assertEqual(run.returncode, 0, run.stderr)
        lines = run.stdout.splitlines()
        self.assertEqual(len(lines), 2, run.stdout)
        self.assertEqual(lines[0], f"llamabro {self.big_mb:.1f} MB download, 1.3 MB installed")
        small_mb = self.small.stat().st_size / 1_000_000
        self.assertEqual(lines[1], f"llamabro-hub {small_mb:.2f} MB download, 0.04 MB installed")

    def test_check_passes_within_five_percent(self):
        run = self.readme_with(
            f"| llamabro | <!-- size:llamabro -->{self.big_mb * 1.04:.2f}<!-- /size --> MB |\n"
            f"<!-- size:llamabro-hub -->{self.small.stat().st_size / 1_000_000:.2f}<!-- /size -->\n")
        self.assertEqual(run.returncode, 0, run.stderr)
        self.assertIn("dep-sizes: 2 sizes match", run.stdout)

    def test_check_fails_beyond_five_percent(self):
        says = round(self.big_mb * 1.2, 1)
        run = self.readme_with(f"<!-- size:llamabro -->{says}<!-- /size -->")
        self.assertEqual(run.returncode, 1)
        self.assertIn(f"dep-sizes: llamabro says {says}, its AAR is {self.big_mb:.1f} MB", run.stderr)

    def test_check_fails_when_the_aar_is_missing(self):
        run = self.readme_with("<!-- size:llamabro-rag -->0.5<!-- /size -->")
        self.assertEqual(run.returncode, 1)
        self.assertIn("dep-sizes: llamabro-rag has no release AAR", run.stderr)

    def test_check_fails_on_a_malformed_marker(self):
        for text in ("<!-- size:llamabro -->8.4", "<!-- size:llamabro -->about 8<!-- /size -->"):
            run = self.readme_with(text)
            self.assertEqual(run.returncode, 1, text)
            self.assertIn("dep-sizes:", run.stderr)

    def test_check_reports_every_problem_before_exiting(self):
        run = self.readme_with("<!-- size:llamabro-rag -->0.5<!-- /size --> <!-- size:llamabro-server -->1<!-- /size -->")
        self.assertEqual(run.returncode, 1)
        self.assertIn("llamabro-rag", run.stderr)
        self.assertIn("llamabro-server", run.stderr)


if __name__ == "__main__":
    unittest.main()
