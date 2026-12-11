#!/usr/bin/env python3
"""release-page.py: a release page has no wrapped lines, links its entries and ends with how to install."""
import importlib.util
import pathlib
import re
import subprocess
import sys
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[3]
SCRIPT = ROOT / "sdk/scripts/release-page.py"
spec = importlib.util.spec_from_file_location("release_page", SCRIPT)
release_page = importlib.util.module_from_spec(spec)
spec.loader.exec_module(release_page)

NOTES = """# Release notes

## Unreleased

## 9.9.9

One sentence that says what the release is,
wrapped over two lines.

- **A change** (D1) as Llama Chat does, wrapped
  over two lines, with `D2` in code and a [link](decisions.md#d1).
  - A nested point (F1, F99999)
    that is also wrapped.
- A second change; see the [guide](../sdk/README.md) and [upstream](https://example.com/D1).

```kotlin
val wrapped = "D1 stays
  as written"
```

| Name | Value |
|---|---|
| a | D1 |

## 9.9.8

- An older change.
"""


class ReleasePageTest(unittest.TestCase):
    def setUp(self):
        self.page = release_page.page(NOTES, "9.9.9")
        self.lines = self.page.splitlines()

    def test_a_paragraph_and_a_list_item_are_one_line_each(self):
        self.assertIn("One sentence that says what the release is, wrapped over two lines.", self.lines)
        item = next(line for line in self.lines if line.startswith("- **A change**"))
        self.assertIn("wrapped over two lines, with", item)
        nested = next(line for line in self.lines if line.startswith("  - A nested point"))
        self.assertTrue(nested.endswith("that is also wrapped."))

    def test_code_blocks_and_tables_stay_as_written(self):
        self.assertIn('val wrapped = "D1 stays', self.lines)
        self.assertIn('  as written"', self.lines)
        self.assertIn(f"| a | [D1]({release_page.BLOB}/docs/decisions.md#d1) |", self.lines)

    def test_entries_that_exist_are_linked_outside_code_and_links(self):
        blob = release_page.BLOB  # a fork's CI builds links to the fork
        self.assertIn(f"([D1]({blob}/docs/decisions.md#d1))", self.page)
        self.assertIn(f"[F1]({blob}/docs/research/findings.md#f1)", self.page)
        self.assertIn("F99999)", self.page, "an entry that does not exist stays bare")
        self.assertNotIn("[F99999]", self.page)
        self.assertIn("`D2`", self.page, "an entry in code stays as written")
        self.assertIn("[upstream](https://example.com/D1)", self.page, "a link's target is not rewritten")

    def test_relative_links_become_absolute(self):
        blob = release_page.BLOB
        self.assertIn(f"[link]({blob}/docs/decisions.md#d1)", self.page)
        self.assertIn(f"[guide]({blob}/sdk/README.md)", self.page)

    def test_the_footer_says_how_to_install_and_names_llama_chat_when_the_notes_do(self):
        self.assertIn('`implementation("io.github.whyisitworking:llamabro:9.9.9")` from Maven Central.', self.page)
        self.assertIn("Google Play", self.page)
        self.assertIn("Llama Chat is llama-server's own web client", self.page)
        self.assertNotIn("Llama Chat is", release_page.page(NOTES, "9.9.8"))

    def test_only_the_version_s_section_is_used(self):
        self.assertNotIn("An older change", self.page)
        self.assertIsNone(release_page.page(NOTES, "Unreleased"))
        self.assertIsNone(release_page.page(NOTES, "1.0.0"))

    def test_the_command_prints_the_page_and_fails_without_notes(self):
        with tempfile.TemporaryDirectory() as tmp:
            notes = pathlib.Path(tmp) / "notes.md"
            notes.write_text(NOTES)
            ok = subprocess.run([sys.executable, str(SCRIPT), "9.9.9", str(notes)], capture_output=True, text=True)
            self.assertEqual(ok.returncode, 0)
            self.assertEqual(ok.stdout, self.page)
            missing = subprocess.run([sys.executable, str(SCRIPT), "1.0.0", str(notes)], capture_output=True, text=True)
            self.assertEqual(missing.returncode, 1)
            self.assertEqual(missing.stdout, "")

    def test_every_released_section_builds_and_opens_with_a_summary(self):
        # a page's first line is what a visitor reads: a sentence, not a list (CONTRIBUTING.md, After a release)
        notes = (ROOT / "docs/release-notes.md").read_text()
        versions = [v for v in re.findall(r"^## (.+)$", notes, re.M) if v != "Unreleased"]
        self.assertTrue(versions)
        for version in versions:
            built = release_page.page(notes, version)
            self.assertIsNotNone(built, version)
            first = built.splitlines()[0]
            self.assertFalse(re.match(r"\s*([-*#|]|\d+\.)", first), f"{version} opens with a summary: {first[:60]}")
            # nothing is left wrapped: outside code, a line that is not a list item, a heading or a table row
            # never follows another line of text without a blank line between them
            fenced, before = False, ""
            for line in built.split("\n---\n")[0].splitlines():
                starts_block = release_page.ITEM.match(line) or release_page.ALONE.match(line)
                if release_page.FENCE.match(line):
                    fenced = not fenced
                elif not fenced and line.strip() and before.strip() and not starts_block:
                    self.assertTrue(release_page.ALONE.match(before), f"{version}: a wrapped line is left: {line[:60]}")
                before = line


if __name__ == "__main__":
    unittest.main()
