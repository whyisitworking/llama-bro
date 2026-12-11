#!/usr/bin/env python3
"""The README's structure (docs/design/readme.md): its sections, one feature list, frame sizes, caps and links.

usage: python3 sdk/scripts/tests/readme-structure-test.py

It reads the repository's own README.md, so the page cannot drift from the design it was built to.
"""
import re
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
README = Path(sys.argv.pop(1) if len(sys.argv) > 1 and sys.argv[1].endswith(".md") else ROOT / "README.md").read_text()
RELEASE_NOTES = (ROOT / "docs" / "release-notes.md").read_text()

SECTIONS = ["Features", "Demo app", "What's new", "Installation", "Usage", "Performance", "Compared",
            "Built on llama.cpp", "Status", "FAQ", "Story", "Documentation", "Contributing", "License"]
FEATURE_IDS = ["chat", "tools", "typed-output", "images", "transcription", "voice", "models", "search", "documents",
               "speed", "server", "testing"]
FEATURES = ["Chat", "Tools", "Typed output", "Images", "Transcription", "Voice", "Models", "Search", "Documents",
            "Speed", "Server", "Testing"]
SIZED = ["llamabro", "llamabro-hexagon", "llamabro-opencl", "llamabro-hub", "llamabro-hub-work", "llamabro-typed",
         "llamabro-rag", "llamabro-server"]
MAX_SNIPPET_LINES = 5
MAX_CODE_COLUMNS = 100
MAX_CARD_WORDS = 15
MAX_OPENING_WORDS = 25
MAX_STORY_SENTENCES = 5
MAX_STATUS_ITEMS = 4
OPENS_WITH_PROSE = ["Features", "Demo app", "Installation", "Usage", "Performance", "Compared", "Built on llama.cpp",
                    "Status"]


def lines_of(text):
    return text.split("\n")


def fence_free(text):
    """The text with fenced blocks removed, so a `## ` inside a snippet is not a heading."""
    kept, inside = [], False
    for line in lines_of(text):
        if line.startswith("```"):
            inside = not inside
        elif not inside:
            kept.append(line)
    return "\n".join(kept)


def headings(text, level):
    return re.findall(rf"^{'#' * level} (.+)$", fence_free(text), re.M)


def section(name):
    """The body of the `## name` section, up to the next `## `."""
    parts = re.split(r"^## ", README, flags=re.M)
    for part in parts[1:]:
        title, _, body = part.partition("\n")
        if title.strip() == name:
            return body
    raise AssertionError(f"no section {name!r}")


def between(start, end):
    return README[README.index(f"\n## {start}\n"):README.index(f"\n## {end}\n")]


def slug(heading):
    """GitHub's anchor for a heading: lowercase, punctuation dropped, spaces to hyphens."""
    text = heading.replace("`", "").lower()
    return re.sub(r"[^\w\- ]", "", text).replace(" ", "-")


def frames():
    """Each `### ` frame of Usage after Quick start: (heading, the line above it, its body)."""
    usage = lines_of(section("Usage"))
    starts = [i for i, line in enumerate(usage) if line.startswith("### ")]
    result = []
    for n, i in enumerate(starts):
        end = starts[n + 1] if n + 1 < len(starts) else len(usage)
        result.append((usage[i], usage[i - 1], "\n".join(usage[i + 1:end])))
    return [f for f in result if not f[0].startswith("### Quick start")]


def plain(text):
    """Prose as a reader counts it: markers, tags and link targets gone, link text kept, code marks dropped."""
    text = re.sub(r"<!--.*?-->", "", text, flags=re.S)
    text = re.sub(r"<[^>]+>", "", text)
    text = re.sub(r"\[([^\]]*)\]\([^)]*\)", r"\1", text)
    return re.sub(r"\s+", " ", text.replace("`", "")).strip()


def sentences(text):
    return [s for s in re.split(r"(?<=[.!?])\s+", plain(text)) if s]


def opening_sentence(name):
    """The first sentence of the section's first prose paragraph."""
    paragraph = next(p for p in re.split(r"\n\s*\n", section(name)) if p.strip())
    return sentences(paragraph)[0]


def fenced_blocks(text):
    return re.findall(r"^```[^\n]*\n(.*?)^```", text, re.M | re.S)


def table_data_rows(text):
    """Like table_rows, but a section with several tables yields each table's data rows."""
    out, header_next = [], True
    for line in lines_of(text):
        if line.startswith("|"):
            if re.fullmatch(r"\|[-:| ]+\|", line):
                continue
            if header_next:
                header_next = False
                continue
            out.append([c.strip() for c in line.strip().strip("|").split("|")])
        else:
            header_next = True
    return out


def bullets_after(label, text):
    """The `- ` items of the list that follows the bold label `**label**`."""
    lines = lines_of(text)
    start = next(i for i, line in enumerate(lines) if f"**{label}" in line)
    items = []
    for line in lines[start + 1:]:
        if line.startswith("- "):
            items.append(line)
        elif items and line.strip() and not line.startswith("  "):
            break
    return items


class ReadmeStructureTest(unittest.TestCase):
    def test_sections_in_order(self):
        found = headings(README, 2)
        self.assertEqual(found, SECTIONS)

    def test_the_quick_start_has_no_gradle(self):
        usage = section("Usage")
        self.assertNotIn("implementation(", usage)
        self.assertNotIn("[libraries]", usage)
        quick = usage[usage.index("### Quick start"):usage.index("\n<a id=")]
        steps = re.findall(r"^(\d)\. ", quick, re.M)
        self.assertEqual(steps, ["1", "2"])

    def test_one_feature_list(self):
        grid = section("Features")
        names = re.findall(r'<a href="#[^"]+">([^<]+)</a>', grid)
        self.assertEqual(names, FEATURES)
        titles = [re.split(r"`", f[0][4:])[0].strip() for f in frames()]
        self.assertEqual(titles, FEATURES)

    def test_the_feature_grid_is_two_columns(self):
        # three columns scroll sideways on a phone (docs/design/readme.md, Features); the page has one layout
        rows = re.findall(r"<tr>(.*?)</tr>", section("Features"), re.S)
        self.assertEqual([row.count("<td") for row in rows], [2] * 6)

    def test_one_name_per_thing(self):
        # D283: chips, thinking, drafting; a model reads a prompt. Code keeps the API's own names.
        prose = re.sub(r"`[^`]*`", "", fence_free(README))
        self.assertIsNone(re.search(r"\bprocessors?\b", prose, re.I), "the NPU, GPU and CPU are chips")
        self.assertIsNone(re.search(r"\breasoning\b", prose, re.I), "prose says thinking")
        self.assertIsNone(re.search(r"prompt processing|\bprefill", prose, re.I), "a model reads a prompt")
        self.assertEqual(len(re.findall(r"speculative decod", prose, re.I)), 1, "drafting, with its other name once")

    def test_features_has_no_code(self):
        between_ = between("Features", "What's new")
        self.assertNotIn("```", between_)
        self.assertNotIn("<pre", between_)

    def test_a_frame_is_one_short_snippet(self):
        found = frames()
        self.assertEqual(len(found), len(FEATURES))
        for heading, above, body in found:
            with self.subTest(heading):
                self.assertRegex(above, r'^<a id="[\w-]+"></a>$')
                self.assertRegex(heading, r"^### [^`]+ `[\w-]+`")
                blocks = fenced_blocks(body)
                self.assertEqual(len(blocks), 1)
                code = blocks[0].rstrip("\n").split("\n")
                self.assertLessEqual(len(code), MAX_SNIPPET_LINES)
                for line in code:
                    self.assertLessEqual(len(line), MAX_CODE_COLUMNS, line)
                self.assertEqual(len(re.findall(r"^More:", body, re.M)), 1)

    def test_caps(self):
        news = table_data_rows(section("What's new"))
        self.assertLessEqual(len(news), 4)
        # the Demo app is a gallery: six screens, each one picture over a caption of at most six words
        demo = section("Demo app")
        cells = re.findall(r"<td[^>]*>(.*?)</td>", demo, re.S)
        self.assertEqual(len(cells), 6, "the Demo app shows six screens")
        for cell in cells:
            self.assertEqual(len(re.findall(r"<img\b", cell)), 1, cell[:60])
            # the screen follows the reader's theme: a dark source beside the light picture
            self.assertRegex(cell, r'<source media="\(prefers-color-scheme: dark\)" srcset="[^"]+"', cell[:60])
            caption = re.sub(r"<[^>]+>", " ", cell).split()
            self.assertTrue(1 <= len(caption) <= 6, f"a caption is at most six words: {' '.join(caption)}")
        self.assertNotIn("<li>", demo, "the gallery carries no lists")
        self.assertLessEqual(len(table_data_rows(section("Built on llama.cpp"))), 6)
        faq = [line for line in lines_of(section("FAQ")) if re.match(r"\*\*[^*]+\?\*\*", line)]
        self.assertLessEqual(len(faq), 4)
        self.assertLessEqual(len(bullets_after("Known issues", section("Status"))), 4)

    def test_compared_is_a_dated_sourced_table(self):
        body = section("Compared")
        sentence = next(line for line in lines_of(body) if line.strip())
        self.assertRegex(sentence, r"(January|February|March|April|May|June|July|August|September|October|November"
                                   r"|December) \d{4}")
        self.assertLessEqual(len(sentence.split()), 25)
        header = next(line for line in lines_of(body) if line.startswith("|"))
        # a label column, then Llama Bro and the three alternatives
        self.assertEqual(len(header.strip().strip("|").split("|")), 5)
        rows = table_data_rows(body)
        self.assertLessEqual(len(rows), 6)
        for row in rows:
            self.assertEqual(len(row), 5, row)
            for cell in row[2:]:
                with self.subTest(cell):
                    self.assertTrue(re.search(r"\]\(https?://", cell) or "not stated" in cell, cell)
        self.assertRegex(body, r"(?i)not stated. means")

    def test_in_page_links_resolve(self):
        targets = set(re.findall(r'<a id="([^"]+)"', README))
        targets |= {slug(h) for level in (2, 3) for h in headings(README, level)}
        links = re.findall(r"\]\(#([^)]+)\)", fence_free(README)) + re.findall(r'href="#([^"]+)"', README)
        self.assertTrue(links)
        for link in links:
            self.assertIn(link, targets, f"#{link} points at nothing")

    def test_the_shipped_llama_cpp_build_is_llama_build(self):
        # the badge and the FAQ name the build the SDK ships; the benchmark's own build is another fact and has its
        # own markers (the FAQ once borrowed one and showed the run's older build)
        shipped = (ROOT / "sdk" / "native" / "llama.build").read_text().strip()
        named = re.findall(r"badge/llama\.cpp-(b\d+)-", README) + re.findall(r'alt="llama\.cpp build (b\d+)"', README)
        named += re.findall(r"\bb\d{4,}\b", section("FAQ"))
        # Performance names the run's build in a bench: marker and, beside it, the build shipped since
        named += re.findall(r"\bb\d{4,}\b", re.sub(r"<!--\s*bench:.*?<!--\s*/bench\s*-->", "", section("Performance")))
        self.assertGreaterEqual(len(named), 4)
        self.assertEqual(set(named), {shipped})
        self.assertNotIn("bench:meta", section("FAQ"))

    def test_versions_are_the_latest_release(self):
        released = re.findall(r"^## (\d+\.\d+\.\d+-alpha)", RELEASE_NOTES, re.M)[0]
        # every literal, in a fence or inline, except What's new's rows, which name the past releases,
        # and a picture's alt text, which names the dates of a story
        without_history = "\n".join(re.sub(r'alt="[^"]*"', "", line) for line in lines_of(README)
                                    if not re.match(r"\| \*\*\d", line))
        versions = re.findall(r"\d+\.\d+\.\d+-alpha", without_history)
        self.assertTrue(versions)
        for version in versions:
            self.assertEqual(version, released)
        first = table_data_rows(section("What's new"))[0][0]
        self.assertIn(released, first)

    def test_a_feature_card_is_at_most_fifteen_words(self):
        cards = re.findall(r'<td[^>]*><a href="#[^"]+">[^<]+</a><br>(.*?)</td>', section("Features"), re.S)
        self.assertEqual(len(cards), len(FEATURES))
        for name, card in zip(FEATURES, cards):
            with self.subTest(name):
                self.assertLessEqual(len(plain(card).split()), MAX_CARD_WORDS, plain(card))

    def test_a_feature_card_links_its_own_frame(self):
        links = re.findall(r'<td[^>]*><a href="#([^"]+)">([^<]+)</a><br>', section("Features"))
        self.assertEqual([name for _, name in links], FEATURES)
        self.assertEqual([target for target, _ in links], FEATURE_IDS)

    def test_a_section_opens_with_a_sentence_of_at_most_twenty_five_words(self):
        for name in OPENS_WITH_PROSE:
            with self.subTest(name):
                opening = opening_sentence(name)
                self.assertLessEqual(len(opening.split()), MAX_OPENING_WORDS, opening)

    def test_the_story_is_at_most_five_sentences(self):
        paragraph = next(p for p in re.split(r"\n\s*\n", section("Story")) if p.startswith("I "))
        self.assertLessEqual(len(sentences(paragraph)), MAX_STORY_SENTENCES)

    def test_each_status_list_is_at_most_four_items(self):
        status = section("Status")
        for label in ["Not yet suited", "Known issues", "Next"]:
            with self.subTest(label):
                self.assertLessEqual(len(bullets_after(label, status)), MAX_STATUS_ITEMS)

    def test_the_apk_link_is_unchanged(self):
        # the release workflow depends on it (.github/workflows/release.yml)
        self.assertIn("releases/latest/download/llama-bro-demo.apk", README)

    def test_what_can_go_stale_is_a_marker(self):
        sized = {}
        for cells in table_data_rows(section("Installation")):
            if len(cells) == 4:
                for module in re.findall(r"`([\w-]+)`", cells[0]):
                    sized[module] = cells[2]
        for module in SIZED:
            self.assertRegex(sized[module], r"^<!-- size:" + module + r" -->[\d.]+<!-- /size -->")
        for module, cell in sized.items():
            if module not in SIZED:
                self.assertEqual(cell, "", module)
        performance = section("Performance")
        for field in ["android", "llamaCppBuild", "sdkCommit", "date"]:
            self.assertRegex(performance, rf"<!-- bench:meta\.{field} -->.+?<!-- /bench -->")
        for name in re.findall(r'(?:src|srcset)="(assets/readme/[^"]+)"', README):
            self.assertTrue((ROOT / name).exists(), name)

    def test_every_local_picture_exists(self):
        # wherever it points: assets/readme/, the demo's committed renders, anywhere
        paths = re.findall(r'(?:src|srcset)="([^"]+)"', README)
        self.assertTrue(paths)
        for path in paths:
            if not path.startswith("http"):
                self.assertTrue((ROOT / path).exists(), f"{path} does not exist")


if __name__ == "__main__":
    unittest.main(argv=sys.argv[:1] + ["-v"])
