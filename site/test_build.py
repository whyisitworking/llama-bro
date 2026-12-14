"""The site check fails on what it exists to catch (D289): a guide section with no page, a broken link, a missing
anchor and a number that differs from the benchmark run. Run: python3 site/test_build.py"""

import contextlib
import io
import shutil
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build  # noqa: E402


class SiteCheck(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp())
        self.content = self.tmp / "content"
        shutil.copytree(build.SITE / "content", self.content)
        self.saved = (build.CONTENT, build.read)
        build.CONTENT = self.content

    def tearDown(self):
        build.CONTENT, build.read = self.saved
        shutil.rmtree(self.tmp)

    def check(self):
        err = io.StringIO()
        with contextlib.redirect_stderr(err), contextlib.redirect_stdout(io.StringIO()):
            try:
                code = build.build(self.tmp / "site", check=True, og=False)
            except SystemExit as e:
                code = e.code
        return code, err.getvalue()

    def edit(self, name, old, new):
        path = self.content / name
        text = path.read_text()
        self.assertIn(old, text)
        path.write_text(text.replace(old, new, 1))

    def test_the_site_as_it_is_passes(self):
        code, err = self.check()
        self.assertEqual(code, 0, err)

    def test_a_broken_link_fails(self):
        self.edit("use-cases.md", "../../sdk/README.md#tools", "../../sdk/NOPE.md")
        code, err = self.check()
        self.assertEqual(code, 1)
        self.assertIn("NOPE.md, which doesn't exist", err)

    def test_a_missing_anchor_fails(self):
        self.edit("use-cases.md", "#tools", "#no-such-heading")
        code, err = self.check()
        self.assertEqual(code, 1)
        self.assertIn("#no-such-heading in sdk/README.md is on no page", err)

    def test_a_number_that_differs_from_the_run_fails(self):
        self.edit("use-cases.md", "-->0.33<!--", "-->0.34<!--")
        code, err = self.check()
        self.assertEqual(code, 1)
        self.assertIn("a benchmark number differs from the run", err)

    def test_a_guide_section_with_no_page_fails(self):
        real = build.read
        build.read = lambda path: real(path) + ("\n## A new section\n\nText.\n" if path == "sdk/README.md" else "")
        code, err = self.check()
        self.assertEqual(code, 1)
        self.assertIn("'## A new section' has no page", err)

    def test_a_conversation_with_no_question_fails(self):
        with self.assertRaises(SystemExit) as raised:
            build.hero_conversations("## a: A title\nno question\n---\nA reply.\n")
        self.assertIn("'a: A title' needs a title, a question: line, --- and a reply", str(raised.exception))
        hero = build.hero_conversations("## a: A title\nquestion: Q?\n---\nA **reply**.\n")
        self.assertEqual(hero["conversations"], [{"title": "A title", "question": "Q?", "text": "A **reply**."}])

    def test_a_script_or_stylesheet_link_carries_its_content_hash(self):
        url = build.asset("site.js")
        self.assertRegex(url, r"^static/site\.js\?v=[0-9a-f]{10}$")
        real = build.SITE
        try:
            build.SITE = self.tmp / "copy"
            shutil.copytree(real / "static", build.SITE / "static")
            (build.SITE / "static" / "site.js").write_text("// changed\n")
            self.assertNotEqual(build.asset("site.js"), url)
        finally:
            build.SITE = real


if __name__ == "__main__":
    unittest.main()
