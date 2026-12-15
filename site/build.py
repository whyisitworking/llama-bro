"""Builds the docs site from the repository's own files, so the site never retypes them (D289).

    python3 site/build.py [--out DIR]     build into DIR (default site/_site)
    python3 site/build.py --check         build into a temporary folder and fail on a broken link, a missing anchor,
                                          a source section the site doesn't place, or a number that differs from
                                          the benchmark run

The README's pitch, features and usage frames, the SDK guide's sections, BENCHMARKS.md, the release notes, the story,
the roadmap, the privacy policy, the demo app's guide and the findings' "Start here" become pages. The only text
written for the site is in site/content/: the home page's headings, the use cases, the hero's conversations and the help
wanted page. Every number comes from research/bench/results.json through sdk/scripts/bench.py.
"""

import argparse
import datetime
import hashlib
import html
import importlib.util
import json
import re
import shutil
import subprocess
import sys
import tempfile
from dataclasses import dataclass, field
from pathlib import Path
from posixpath import dirname as posix_dirname, join as posix_join, normpath as posix_normpath
from posixpath import relpath as posix_relpath
from urllib.parse import urljoin, urlsplit

from jinja2 import Environment, FileSystemLoader
from markupsafe import Markup
from markdown_it import MarkdownIt
from pygments import highlight as pygments_highlight
from pygments.formatters import HtmlFormatter
from pygments.lexers import get_lexer_by_name
from pygments.util import ClassNotFound

SITE = Path(__file__).resolve().parent
ROOT = SITE.parent
REPO = "https://github.com/whyisitworking/llama-bro"
BASE_URL = "https://whyisitworking.github.io/llama-bro/"
PLAY = "https://play.google.com/store/apps/details?id=com.suhel.llamabro.demo"
APK = "https://github.com/whyisitworking/llama-bro/releases/latest/download/llama-bro-demo.apk"
MAVEN = "https://central.sonatype.com/namespace/io.github.whyisitworking"
CONTENT = SITE / "content"  # the site's own text; the tests point it at a changed copy

spec = importlib.util.spec_from_file_location("bench", ROOT / "sdk/scripts/bench.py")
bench = importlib.util.module_from_spec(spec)
spec.loader.exec_module(bench)

# Each SDK guide section's page: its address, a title phrased the way people search, and the rail's shorter name.
# A guide section missing here, or a name here with no section, fails the build: the map is the one place to edit.
GUIDE = {
    "Five minutes: a chat screen": ("chat-screen", "Build an on-device chat screen in Kotlin", "A chat screen in five minutes"),
    "Tools": ("tool-calling", "Tool calling with a local model on Android", "Tool calling"),
    "Request options": ("request-options", "Request options: sampling, thinking and limits", "Request options"),
    "Without a conversation": ("completions", "Completions without a conversation", "Without a conversation"),
    "Pictures and speech": ("images-and-speech", "Images, transcription and voice on Android", "Images and speech"),
    "Embeddings and rerank": ("embeddings", "Embeddings and rerank on Android", "Embeddings and rerank"),
    "Typed output and tools": ("structured-output", "Structured output and typed tools in Kotlin", "Typed output"),
    "Your own documents": ("rag", "On-device RAG on Android", "Your own documents"),
    "Errors": ("errors", "Errors and how to handle them", "Errors"),
    "Testing your app": ("testing", "Testing an app that uses Llama Bro", "Testing your app"),
    "Loading": ("loading", "Loading a GGUF model", "Loading a model"),
    "Downloading from Hugging Face": ("hugging-face", "Download GGUF models from Hugging Face on Android", "Hugging Face downloads"),
    "Context size": ("context-size", "Context size and memory on a phone", "Context size"),
    "Faster chips": ("npu-gpu", "Run llama.cpp on the Snapdragon NPU and Adreno GPU", "NPU and GPU"),
    "Serving on Wi-Fi": ("server", "llama-server on Android, over Wi-Fi", "llama-server over Wi-Fi"),
    "How it works": (None, None, None),  # the How it works page, with the diagram
}
# README sections the site places somewhere; any other section stays on GitHub, where links to it go.
README_PLACED = {"Features", "Demo app", "Installation", "Usage", "Performance", "Built on llama.cpp", "Status", "FAQ",
                 "Story", "Contributing"}
README_ON_GITHUB = {"What's new", "Compared", "Documentation", "License"}
# Files the site shows whole, at these addresses.
WHOLE = {"BENCHMARKS.md": "docs/performance/", "docs/release-notes.md": "docs/release-notes/", "STORY.md": "story/",
         "ROADMAP.md": "roadmap/", "PRIVACY.md": "privacy/"}

COMMENT = re.compile(r"<!--.*?-->", re.S)
# an SVG <use href="#icon"> names a symbol in the page's own icon sheet, not a link
LINK_ATTR = re.compile(r'(?<!<use )\b(href|src|srcset)="([^"]*)"')
HEADING = re.compile(r"<h([1-6])>(.*?)</h\1>", re.S)
TAG = re.compile(r"<[^>]+>")


def fail(message):
    print(f"site: {message}", file=sys.stderr)
    sys.exit(1)


def read(path):
    return (ROOT / path).read_text()


def strip_comments(text):
    """Drops HTML comments, the bench: and size: markers among them, keeping the numbers between them."""
    return COMMENT.sub("", text)


def slug(text):
    """GitHub's heading anchor: tags and punctuation dropped, lower case, spaces to hyphens."""
    text = html.unescape(TAG.sub("", text)).strip().lower()
    return re.sub(r"[^\w\- ]", "", text).replace(" ", "-")


def plain(markdown_text):
    text = " ".join(re.sub(r"!?\[([^\]]*)\]\([^)]*\)", r"\1", markdown_text).split())
    # code spans stay as written (`ask<Review>()`, `Q4_K_M`); only prose loses its tags and emphasis marks
    parts = re.split(r"`([^`]*)`", text)
    return "".join(part if i % 2 else html.unescape(TAG.sub("", re.sub(r"\*|(?<!\w)_|_(?!\w)", "", part)))
                   for i, part in enumerate(parts))


def first_paragraph(markdown_text):
    markdown_text = re.sub(r"(?ms)^```.*?^```", "", strip_comments(markdown_text))
    for para in re.split(r"\n\s*\n", markdown_text):
        p = para.strip()
        if p and not p.startswith(("#", "```", "<", "|", "-", "*", ">")) and not re.match(r"\d+\. ", p):
            p = plain(p)
            return p[:-1] + "." if p.endswith(":") else p
    return ""


def describe(markdown_text, limit=160):
    p = first_paragraph(markdown_text)
    return p if len(p) <= limit else p[:limit - 1].rsplit(" ", 1)[0] + "…"


def sections(text, level=2):
    """A Markdown file split at its headings of one level: (preamble, [(heading, body), ...])."""
    parts = re.split(rf"(?m)^{'#' * level} ", text)
    out = []
    for chunk in parts[1:]:
        heading, _, body = chunk.partition("\n")
        out.append((heading.strip(), body))
    return parts[0], out


def rebase(text, source, target):
    """Rewrites a passage's relative links, written beside `source`, to read the same from beside `target`."""
    def one(url):
        if not url or re.match(r"^[a-z]+:", url) or url.startswith(("#", "//")):
            return url
        path, hash_, anchor = url.partition("#")
        moved = posix_relpath(posix_normpath(posix_join(posix_dirname(source), path)), posix_dirname(target) or ".")
        return moved + hash_ + anchor
    text = re.sub(r"(?<!!)\]\(([^)\s]+)\)", lambda m: f"]({one(m.group(1))})", text)
    return LINK_ATTR.sub(lambda m: f'{m.group(1)}="{one(m.group(2))}"', text)


def shift_headings(text, by):
    """Moves every ATX heading down (by > 0) or up a level, outside code fences."""
    out, fence = [], False
    for line in text.split("\n"):
        if line.startswith("```"):
            fence = not fence
        elif not fence and re.match(r"#{1,6} ", line):
            hashes = len(line) - len(line.lstrip("#"))
            line = "#" * max(1, min(6, hashes + by)) + line[hashes:]
        out.append(line)
    return "\n".join(out)


# rendering

FORMATTER = HtmlFormatter(nowrap=True)


def highlight_code(code, lang):
    try:
        lexer = get_lexer_by_name(lang or "text")
    except ClassNotFound:
        lexer = get_lexer_by_name("text")
    return pygments_highlight(code, lexer, FORMATTER)


def code_lines(code, lang):
    """Highlighted code as one block per line, each carrying its indent, so a long line can wrap under itself."""
    raw = code.rstrip("\n").split("\n")
    lines = highlight_code(code, lang).rstrip("\n").split("\n")  # Pygments closes its spans at each line's end
    if len(raw) != len(lines):
        fail(f"highlighting changed the line count of a {lang} snippet")
    out = []
    for text, line in zip(raw, lines):
        indent = len(text) - len(text.lstrip(" "))
        lead = re.match(r'<span class="w">( +)</span>', line)
        if not (indent and lead and len(lead.group(1)) >= indent):
            indent = 0
        elif len(lead.group(1)) == indent:
            line = line[lead.end():]
        else:
            line = f'<span class="w">{lead.group(1)[indent:]}</span>' + line[lead.end():]
        out.append(f'<span class="ln" style="--i:{indent}">{line}</span>')
    return "".join(out)


def make_markdown():
    md = MarkdownIt("commonmark", {"html": True}).enable(["table", "strikethrough"])

    def fence(self, tokens, idx, options, env):
        token = tokens[idx]
        lang = token.info.strip().split(" ")[0]
        body = highlight_code(token.content, lang)
        return (f'<div class="code"><button class="copy" type="button" aria-label="Copy the code"><svg aria-hidden="true"><use href="#copy"/></svg>Copy</button>'
                f'<pre><code class="language-{html.escape(lang or "text")}">{body}</code></pre></div>\n')

    md.add_render_rule("fence", fence)
    return md


MD = make_markdown()


def render(markdown_text):
    """Markdown to HTML with GitHub's heading anchors, so links written for GitHub land on the same heading here."""
    out = MD.render(strip_comments(markdown_text))
    seen = {}

    def anchor(m):
        level, inner = m.groups()
        base = slug(inner)
        n = seen.get(base, 0)
        seen[base] = n + 1
        hid = base if n == 0 else f"{base}-{n}"
        return f'<h{level} id="{hid}">{inner}</h{level}>'

    out = HEADING.sub(anchor, out)
    out = re.sub(r"<table>", '<div class="table"><table>', out).replace("</table>", "</table></div>")
    return out


def ids_in(page_html):
    return set(re.findall(r'\bid="([^"]+)"', page_html)) | set(re.findall(r'<a\s+id="([^"]+)"', page_html))


def toc(page_html):
    return [(int(level), hid, html.unescape(TAG.sub("", inner)).strip())
            for level, hid, inner in re.findall(r'<h([23]) id="([^"]+)">(.*?)</h\1>', page_html, re.S)]


# pages


@dataclass
class Page:
    url: str                  # "" for the home page, else "docs/npu-gpu/"
    title: str                # the <title> and the h1, phrased the way people search
    description: str
    layout: str               # home, doc or page
    body: str = ""            # rendered HTML
    markdown: str = ""        # the page as Markdown, for llms.txt readers
    sources: list = field(default_factory=list)   # repository files the page shows
    nav: str = ""             # the rail's name, docs only
    group: str = ""           # the rail's group, docs only
    context: dict = field(default_factory=dict)

    @property
    def updated(self):
        if not self.sources:
            return None
        out = subprocess.run(["git", "log", "-1", "--format=%cs", "--", *self.sources], cwd=ROOT,
                             capture_output=True, text=True).stdout.strip()
        return out or None


class Site:
    def __init__(self):
        self.readme = read("README.md")
        self.results = json.loads(read("research/bench/results.json"))
        self.pages = []
        _, readme_sections = sections(self.readme)
        self.readme_sections = dict(readme_sections)
        self.version = re.search(r'llamabro = "([^"]+)"', self.readme).group(1)
        self.llama_build = re.search(r"llama\.cpp-(b\d+)", self.readme).group(1)
        self.assets = set()

    def add(self, page):
        if any(p.url == page.url for p in self.pages):
            fail(f"two pages at /{page.url}")
        self.pages.append(page)
        return page

    # numbers, all from the benchmark run

    def num(self, arm, field, divisor=1):
        v = bench.value(self.results, arm, field, divisor)
        if v is None:
            fail(f"the benchmark run has no {arm}.{field}")
        return bench.number(v)

    def bench_meta(self):
        meta = self.results["meta"]
        return {"phone": bench.PHONE_NAMES.get(meta["phone"], meta["phone"]),
                "soc": bench.SOC_NAMES.get(meta["soc"], meta["soc"]), "date": meta["date"], "ram": meta["ramGb"]}

    # the README

    def readme_section(self, name):
        if name not in self.readme_sections:
            fail(f"README.md has no section '## {name}'")
        return self.readme_sections[name]

    def pitch(self):
        top = self.readme.split("\n## ", 1)[0]
        headline = TAG.sub("", re.search(r"<h3[^>]*>(.*?)</h3>", top, re.S).group(1)).strip()
        lede = re.search(r"<p align=\"center\">\s*(A Kotlin SDK.*?)</p>", top, re.S).group(1)
        return headline, " ".join(TAG.sub(" ", lede).split())

    def features(self):
        """The Features grid's twelve cells, each joined to its Usage frame: name, anchor, line, modules, code."""
        cells = re.findall(r'<td[^>]*><a href="#([^"]+)">([^<]+)</a><br>(.*?)</td>',
                           strip_comments(self.readme_section("Features")), re.S)
        usage = self.readme_section("Usage")
        out = []
        for anchor, name, line in cells:
            frame = re.search(rf'<a id="{anchor}"></a>\n### [^\n`]+((?:`[^`]+`\s*)*)\n\n(.*?)\n\n```(\w*)\n(.*?)```\n\n(More:.*?)(?=\n\n|\Z)',
                              usage, re.S)
            if not frame:
                fail(f"README.md: the feature '{name}' (#{anchor}) has no usage frame")
            modules, sentence, lang, code, more = frame.groups()
            more_links = re.findall(r"\[([^\]]+)\]\(([^)]+)\)", more)
            if not more_links:
                fail(f"README.md: the '{name}' frame's More line has no link")
            out.append({"anchor": anchor, "name": name, "line": " ".join(strip_comments(line).split()),
                        "modules": re.findall(r"`([^`]+)`", modules), "sentence": plain(sentence),
                        "code": code_lines(code, lang), "more": more_links[0]})
        if len(out) != 12:
            fail(f"README.md's Features grid has {len(out)} cells, not twelve")
        return out

    def stats(self):
        """The README's four headline numbers, as bench.py's chart_stats draws them."""
        m = self.bench_meta()
        drafted = self.num("edit-ngram-mtp", "predictedTps")
        return [
            {"value": self.num("qwen-npu", "promptTps"), "unit": "t/s", "label": "Reads a prompt",
             "sub": "Qwen3.5 4B on the NPU", "link": "docs/performance/#two-models-on-each-chip"},
            {"value": self.num("qwen-npu", "predictedTps"), "unit": "t/s", "label": "Writes a reply",
             "sub": f"{drafted} t/s with drafting", "link": "docs/performance/#drafting"},
            {"value": self.num("voice", "extra.firstAudioMs", 1000), "unit": "s", "label": "To the first spoken word",
             "sub": "LFM3-Omni 2B", "link": "docs/performance/#waiting-times"},
            {"value": str(bench.CONTRACT_CASES), "unit": f"of {bench.CONTRACT_CASES}", "label": "Answer as llama-server does",
             "sub": "upstream's own tests", "link": "built-on-llama-cpp/"},
        ], m

    def fixes(self):
        body = self.readme_section("Built on llama.cpp")
        rows = re.findall(r"^\| (?!Problem|---)(.*?) \| (.*?) \| (.*?) \|$", body, re.M)
        if not rows:
            fail("README.md: Built on llama.cpp has no table rows of Problem, Fix and Finding")
        return [{"problem": MD.renderInline(p), "fix": MD.renderInline(f), "finding": MD.renderInline(r)}
                for p, f, r in rows]

    def demo_counts(self):
        line = re.search(r"<b>\d+</b>[^\n]*", self.readme_section("Demo app")).group(0)
        # each count kept whole, so a line never starts with its separator
        return " · ".join(f'<span class="count">{part.strip()}</span>' for part in line.strip().split("·"))

    def story_paragraph(self):
        body = strip_comments(self.readme_section("Story"))
        paras = [p for p in re.split(r"\n\s*\n", body) if p.strip() and not p.strip().startswith(("<", "Full"))]
        return " ".join(paras[0].split())

    def register_counts(self):
        decisions = len(re.findall(r'^<a id="d\d+"></a>', read("docs/decisions.md"), re.M))
        findings = len(re.findall(r'^<a id="f\d+"></a>', read("docs/research/findings.md"), re.M))
        return decisions, findings


# site/content files


def content(name):
    return (CONTENT / name).read_text()


def keyed_sections(text):
    """site/content files: `## key: Heading` then the lines under it."""
    _, parts = sections(strip_comments(text))
    out = {}
    for heading, body in parts:
        key, _, title = heading.partition(":")
        out[key.strip()] = {"title": title.strip(), "body": body.strip()}
    return out


def hero_conversations(text):
    """hero.md: each conversation's title, message and reply, in the order the phone plays them."""
    _, parts = sections(strip_comments(text))
    conversations = []
    for heading, body in parts:
        title = heading.partition(":")[2].strip()
        head, sep, reply = body.partition("\n---\n")
        question = re.search(r"^question: (.+)$", head, re.M)
        if not (title and sep and question and reply.strip()):
            raise SystemExit(f"site/content/hero.md: '{heading}' needs a title, a question: line, --- and a reply")
        conversations.append({"title": title, "question": question.group(1), "text": reply.strip()})
    if not conversations:
        raise SystemExit("site/content/hero.md: no conversations")
    return {"conversations": conversations}


def asset(name):
    """A file in site/static/ with its content's hash in the query, so a deploy never pairs a new page with an old,
    cached script or stylesheet."""
    digest = hashlib.sha256((SITE / "static" / name).read_bytes()).hexdigest()[:10]
    return f"static/{name}?v={digest}"


def templates():
    env = Environment(loader=FileSystemLoader(SITE / "templates"), autoescape=True, trim_blocks=True,
                      lstrip_blocks=True)
    env.globals["reply_html"] = lambda text: Markup(reply_html(text))
    env.globals["asset"] = asset
    return env


def reply_html(text):
    """A reply as the phone shows it when it has finished: bold, and line breaks."""
    out = html.escape(text, quote=False)
    return re.sub(r"\*\*(.+?)\*\*", r"<b>\1</b>", out).replace("\n", "<br>")


def build_pages(site):
    headline, lede = site.pitch()
    stats, meta = site.stats()
    home = keyed_sections(content("home.md"))
    hero = hero_conversations(content("hero.md"))
    decisions, findings = site.register_counts()
    tps = site.num("qwen-npu", "predictedTps")

    # docs: Get started, every feature, the guide, then the reference pages
    install = site.readme_section("Installation")
    quick = re.search(r"### Quick start\n(.*?)(?=\n<a id=)", site.readme_section("Usage"), re.S).group(1)
    started_md = f'{lede}\n\n<a id="installation"></a>\n\n## Installation\n{install}\n<a id="quick-start"></a>\n\n## Quick start\n{quick}'
    site.add(Page("docs/", "Run a GGUF model in an Android app", lede, "doc", render(started_md), started_md,
                  ["README.md"], "Get started", "Start"))

    usage = site.readme_section("Usage")
    frames = usage.split("### Quick start", 1)[0] + usage[usage.index("<a id=\"chat\">"):]
    frames = shift_headings(frames, -1)
    frames_md = f'<a id="usage"></a>\n\n{frames}'
    site.add(Page("docs/features/", "Every Llama Bro feature, in a few lines of Kotlin", describe(frames), "doc",
                  render(frames_md), frames_md, ["README.md"], "Every feature", "Start"))

    guide = read("sdk/README.md")
    preamble, guide_sections = sections(guide)
    names = [h for h, _ in guide_sections]
    for name in names:
        if name not in GUIDE:
            fail(f"sdk/README.md: '## {name}' has no page; add it to GUIDE in site/build.py")
    for name in GUIDE:
        if name not in names:
            fail(f"site/build.py: GUIDE names '{name}', which sdk/README.md no longer has")
    how_body = None
    for name, body in guide_sections:
        url, title, nav = GUIDE[name]
        md_text = f'<a id="{slug(name)}"></a>\n\n{shift_headings(body, -1)}'
        if url is None:
            how_body = md_text
            continue
        if url == "chat-screen":
            intro = re.sub(r"^# .*\n", "", preamble).strip()
            md_text = f"{intro}\n\n{md_text}"
        site.add(Page(f"docs/{url}/", title, describe(md_text), "doc", render(md_text), md_text, ["sdk/README.md"],
                      nav, "Guide"))

    bench_md = read("BENCHMARKS.md")
    bench_md = re.sub(r"^# .*\n", "", bench_md)
    bench_md, found = re.subn(r'<p align="center">\s*<picture>.*?board-light\.svg.*?</picture>\s*</p>',
                              '<div class="charts-slot"></div>', bench_md, flags=re.S)
    if found != 1:
        fail("BENCHMARKS.md: the board's picture, which the live charts replace, is not found once")
    perf = site.add(Page("docs/performance/", f"llama.cpp benchmarks on a {meta['soc']} phone: NPU, GPU and CPU",
                         describe(bench_md), "doc", "", bench_md, ["BENCHMARKS.md", "research/bench/results.json"],
                         "Performance", "Reference"))
    perf.body = render('<a id="performance"></a>\n\n' + bench_md)

    notes = shift_headings(re.sub(r"^# .*\n", "", read("docs/release-notes.md")), 0)
    site.add(Page("docs/release-notes/", "Llama Bro release notes", describe(notes), "doc", render(notes), notes,
                  ["docs/release-notes.md"], "Release notes", "Reference"))

    findings_md = read("docs/research/findings.md")
    start = re.search(r"## Start here\n(.*?)\n---", findings_md, re.S).group(1)
    picked = re.findall(r"\[(F\d+)\]\(#(f\d+)\)", start)
    record_md = (f"{decisions} decisions and {findings} findings record every choice in Llama Bro and the measurement "
                 f"behind it. The registers are on GitHub: [decisions](../decisions.md) and "
                 f"[findings](findings.md).\n\n<a id=\"start-here\"></a>\n\n## Start here\n{start}")
    site.add(Page("docs/engineering-record/", "Llama Bro's engineering record: decisions and findings",
                  first_paragraph(record_md), "doc", render(record_md), record_md, ["docs/research/findings.md"],
                  "Engineering record", "Reference", {"source_dir": "docs/research/"}))
    for label, fid in picked:
        entry = re.search(rf'<a id="{fid}"></a>\n### (F\d+\. .*?)\n(.*?)(?=\n<a id="[fd]\d+"></a>|\n## |\Z)',
                          findings_md, re.S)
        if not entry:
            fail(f"findings.md: {label} has no entry")
        heading, body = entry.groups()
        body_md = f'<a id="{fid}"></a>\n\n{body}'
        site.add(Page(f"docs/engineering-record/{fid}/", plain(heading), describe(plain(heading), 160), "doc",
                      render(body_md), body_md, ["docs/research/findings.md"], label, "Engineering record",
                      {"source_dir": "docs/research/"}))

    faq = site.readme_section("FAQ")
    faq_md = f'<a id="faq"></a>\n\n{faq}'
    site.add(Page("docs/faq/", "Llama Bro FAQ", describe(faq), "doc", render(faq_md), faq_md, ["README.md"], "FAQ",
                  "Reference"))

    # landing pages
    features = site.features()
    cases = keyed_sections(content("use-cases.md"))
    intro = cases.pop("intro")
    use_cases = []
    for key, case in cases.items():
        lines = dict(re.findall(r"^(\w+): (.*)$", case["body"], re.M))
        text = re.sub(r"^\w+: .*$", "", case["body"], flags=re.M).strip()
        guide_link = re.match(r"\[([^\]]+)\]\(([^)]+)\)", lines["Guide"]).groups()
        use_cases.append({"id": key, "title": case["title"], "text": MD.renderInline(strip_comments(text)),
                          "modules": re.findall(r"`([^`]+)`", lines["Modules"]), "guide": guide_link})
    cases_md = intro["body"] + "\n\n" + "\n\n".join(
        f"## {c['title']}\n\n{plain(c['text'])}\n\nModules: {', '.join(c['modules'])}. Guide: [{c['guide'][0]}]({c['guide'][1]})."
        for c in use_cases)
    site.add(Page("use-cases/", intro["title"], first_paragraph(intro["body"]), "page", "", cases_md,
                  ["site/content/use-cases.md"],
                  context={"cases": use_cases, "intro": MD.render(intro["body"]), "template": "use-cases.html",
                           "intro_source": "site/content/use-cases.md"}))

    how = keyed_sections(content("how-it-works.md"))
    diagram = {k: {"title": v["title"], "html": MD.renderInline(v["body"])} for k, v in how.items()}
    how_md = how["intro"]["body"] + "\n\n" + how_body
    site.add(Page("how-it-works/", how["intro"]["title"], first_paragraph(how["intro"]["body"]), "page",
                  render(how_body), how_md, ["sdk/README.md", "site/content/how-it-works.md"],
                  context={"template": "how.html", "intro": MD.render(how["intro"]["body"]),
                           "intro_source": "site/content/how-it-works.md",
                           "diagram": diagram, "llama_build": site.llama_build}))

    demo = read("demo/README.md")
    demo_pre, demo_sections = sections(demo)
    demo_lede = first_paragraph(re.sub(r"^# .*\n", "", demo_pre))
    if "For developers" not in [h for h, _ in demo_sections]:
        fail("demo/README.md has no '## For developers', which the site leaves on GitHub")
    kept = [(h, b) for h, b in demo_sections if h != "For developers"]
    demo_md = f'<a id="demo-app"></a>\n\n' + "\n".join(f"## {h}\n{b}" for h, b in kept)
    site.add(Page("app/", "Llama Bro, the offline AI chat app for Android", demo_lede, "page", render(demo_md),
                  demo_lede + "\n\n" + demo_md, ["demo/README.md", "README.md"],
                  context={"template": "app.html", "lede": demo_lede, "counts": site.demo_counts(),
                           "readme_line": first_paragraph(site.readme_section("Demo app"))}))

    story = strip_comments(read("STORY.md"))
    story_rows = re.findall(r"^\| \*\*(.*?)\*\* \| (.*?) \|$", story, re.M)
    if not story_rows:
        fail("STORY.md has no timeline rows (| **when** | text |)")
    timeline = [{"when": w, "text": MD.renderInline(t)} for w, t in story_rows]
    story_md = site.story_paragraph() + "\n\n" + "\n\n".join(f"**{w}.** {t}" for w, t in story_rows)
    site.add(Page("story/", "The Llama Bro story", site.story_paragraph(), "page", "", story_md,
                  ["STORY.md", "README.md"],
                  context={"template": "story.html", "timeline": timeline, "lede": site.story_paragraph(),
                           "intro": first_paragraph(re.sub(r"^# .*\n", "", story))}))

    roadmap = re.sub(r"^# .*\n", "", read("ROADMAP.md"))
    status = site.readme_section("Status")
    roadmap_md = f'{roadmap}\n<a id="status"></a>\n\n## Status\n{shift_headings(status, 0)}'
    site.add(Page("roadmap/", "Llama Bro roadmap and status", first_paragraph(roadmap), "page", render(roadmap_md),
                  roadmap_md, ["ROADMAP.md", "README.md"]))

    built = site.readme_section("Built on llama.cpp")
    built_md = f'<a id="built-on-llamacpp"></a>\n\n{built}'
    site.add(Page("built-on-llama-cpp/", "Built on llama.cpp: what Llama Bro adds and fixes", first_paragraph(built),
                  "page", render(built_md), built_md, ["README.md"]))

    first, help_body = strip_comments(content("help-wanted.md")).strip().split("\n", 1)
    contributing = rebase(site.readme_section("Contributing"), "README.md", "site/content/help-wanted.md")
    help_full = f'{help_body.strip()}\n\n<a id="contributing"></a>\n\n## Contributing\n{contributing}'
    site.add(Page("help-wanted/", first.partition(":")[2].strip(), first_paragraph(help_body), "page",
                  render(help_full), help_full, ["site/content/help-wanted.md", "README.md"]))

    privacy = re.sub(r"^# .*\n", "", read("PRIVACY.md"))
    site.add(Page("privacy/", "Llama Bro privacy policy", first_paragraph(privacy), "page", render(privacy), privacy,
                  ["PRIVACY.md"]))

    # the home page, last: it links to the others
    home_md = (f"# {headline}\n\n{lede}\n\n" + "\n".join(f"- {f['name']}: {f['line']}" for f in features)
               + f"\n\n{site.story_paragraph()}")
    site.add(Page("", "Llama Bro: run llama.cpp and GGUF models inside your Android app", lede, "home", "", home_md,
                  ["README.md"],
                  context={"template": "home.html", "headline": headline, "lede": lede, "stats": stats, "meta": meta,
                           "features": features, "home": {k: {"title": v["title"], "body": MD.renderInline(v["body"])}
                                                          for k, v in home.items()},
                           "hero": hero, "tps": tps, "use_cases": use_cases,
                           "fixes": site.fixes(), "decisions": decisions, "findings": findings,
                           "counts": site.demo_counts(), "story": MD.renderInline(site.story_paragraph()),
                           "llama_build": site.llama_build, "diagram": diagram}))
    return perf


# links


def site_url(url):
    return BASE_URL + url


def rel(from_url, to_url):
    """A link from one page's folder to another page or file, relative so the site works under any base path."""
    target = to_url or "."
    out = posix_relpath(target, from_url or ".")
    if to_url.endswith("/") or to_url == "":
        out = out.rstrip("/") + "/"
    return "./" if out in ("./", "") else out


class Links:
    def __init__(self, site):
        self.site = site
        self.anchors = {}   # (repo file, anchor) -> page url, for every id on a page that shows that file
        for page in site.pages:
            for anchor in ids_in(page.body):
                for source in page.sources:
                    self.anchors.setdefault((source, anchor), page.url)
        self.problems = []

    def page_for_file(self, path):
        if path in WHOLE:
            return WHOLE[path]
        return {"README.md": "", "sdk/README.md": "docs/chat-screen/", "demo/README.md": "app/",
                "site/content/help-wanted.md": "help-wanted/", "site/content/use-cases.md": "use-cases/",
                "site/content/how-it-works.md": "how-it-works/"}.get(path)

    def resolve(self, url, source, page, image=False):
        """A link as written in `source` (a repository file), as it should read on `page`."""
        if not url or re.match(r"^[a-z]+:", url) or url.startswith("//"):
            return url
        parts = urlsplit(url)
        anchor = parts.fragment
        if parts.path:
            path = posix_normpath(posix_join(posix_dirname(source), parts.path))
        else:
            path = source
        if (ROOT / path).is_dir():
            return f"{REPO}/tree/main/{path}"
        if not (ROOT / path).exists():
            self.problems.append(f"{source}: links to {url}, which doesn't exist (on /{page.url})")
            return url
        if not path.endswith(".md"):
            if image or path.startswith(("assets/", "demo/designsystem/src/main/res/")):
                self.site.assets.add(path)
                return rel(page.url, path)
            return f"{REPO}/blob/main/{path}" + (f"#{anchor}" if anchor else "")
        if anchor:
            target = self.anchors.get((path, anchor))
            if target is not None:
                here = target == page.url
                return f"#{anchor}" if here else rel(page.url, target) + f"#{anchor}"
            if path in WHOLE or path == "sdk/README.md":
                self.problems.append(f"{source}: #{anchor} in {path} is on no page (linked from /{page.url})")
            elif anchor not in github_anchors(path):
                self.problems.append(f"{source}: {path}#{anchor} has no such heading on GitHub (on /{page.url})")
            return f"{REPO}/blob/main/{path}#{anchor}"
        target = self.page_for_file(path)
        if target is not None:
            return rel(page.url, target)
        return f"{REPO}/blob/main/{path}"

    def rewrite(self, page_html, source, page):
        def one(m):
            attr, value = m.groups()
            if attr == "srcset":
                value = ", ".join(" ".join([self.resolve(part.split()[0], source, page, True), *part.split()[1:]])
                                  for part in value.split(","))
                return f'{attr}="{value}"'
            url = self.resolve(html.unescape(value), source, page, attr == "src")
            return f'{attr}="{html.escape(url, quote=True)}"'
        return LINK_ATTR.sub(one, page_html)



_github_anchor_cache = {}


def github_anchors(path):
    if path not in _github_anchor_cache:
        text = strip_comments(read(path))
        found, seen = set(re.findall(r'<a id="([^"]+)"', text)), {}
        fence = False
        for line in text.split("\n"):
            if line.startswith("```"):
                fence = not fence
            m = None if fence else re.match(r"#{1,6} (.*)", line)
            if m:
                base = slug(MD.renderInline(m.group(1)))
                n = seen.get(base, 0)
                seen[base] = n + 1
                found.add(base if n == 0 else f"{base}-{n}")
        _github_anchor_cache[path] = found
    return _github_anchor_cache[path]


# output


def nav_groups(site):
    groups = []
    for page in site.pages:
        if page.layout != "doc" or page.group == "Engineering record":
            continue
        if not groups or groups[-1][0] != page.group:
            groups.append((page.group, []))
        groups[-1][1].append(page)
    return groups


def write_fonts(out):
    from fontTools.subset import Options, Subsetter
    from fontTools.ttLib import TTFont
    fonts = out / "fonts"
    fonts.mkdir(parents=True, exist_ok=True)
    for name in ("figtree", "source_serif_4"):
        font = TTFont(ROOT / f"demo/designsystem/src/main/res/font/{name}.ttf")
        options = Options()
        options.flavor = "woff2"
        options.layout_features = ["*"]
        subsetter = Subsetter(options)
        subsetter.populate(unicodes=list(range(0x20, 0x7F)) + list(range(0xA0, 0x180)) +
                           [0x2013, 0x2014, 0x2018, 0x2019, 0x201C, 0x201D, 0x2022, 0x2026, 0x2192, 0x2190, 0x00D7,
                            0x2009, 0x202F, 0x2212, 0x2248, 0x2264, 0x2265, 0x00B7])
        subsetter.subset(font)
        font.flavor = "woff2"
        font.save(fonts / f"{name}.woff2")


def write(site, out, charts_html):
    env = templates()
    links = Links(site)
    groups = nav_groups(site)
    docs = [p for p in site.pages if p.layout == "doc"]
    for page in site.pages:
        source = page.sources[0] if page.sources else "README.md"
        body = page.body.replace('<div class="charts-slot"></div>', charts_html)
        body = links.rewrite(body, source, page)
        ctx = dict(page.context)
        if "intro" in ctx:
            ctx["intro"] = links.rewrite(ctx["intro"], ctx.get("intro_source", source), page)
        if "diagram" in ctx:
            for v in ctx["diagram"].values():
                v["html"] = links.rewrite(v["html"], "site/content/how-it-works.md", page)
        if "features" in ctx:
            for f in ctx["features"]:
                if f["more"]:
                    f["more_url"] = links.resolve(f["more"][1], "README.md", page)
            for f in ctx["fixes"]:
                for k in ("problem", "fix", "finding"):
                    f[k] = links.rewrite(f[k], "README.md", page)
            for s in ctx["stats"]:
                s["href"] = rel(page.url, s["link"])
        for case in ctx.get("cases", ctx.get("use_cases", [])):
            case["guide_url"] = links.resolve(case["guide"][1], "site/content/use-cases.md", page)
            case["html"] = links.rewrite(case["text"], "site/content/use-cases.md", page)
        if "timeline" in ctx:
            for row in ctx["timeline"]:
                row["html"] = links.rewrite(row["text"], "STORY.md", page)
        if "home" in ctx:
            for v in ctx["home"].values():
                v["html"] = links.rewrite(v["body"], "site/content/home.md", page)
        index = docs.index(page) if page in docs and page.group != "Engineering record" else None
        flat = [p for p in docs if p.group != "Engineering record"]
        prev_page = next_page = None
        if page in flat:
            i = flat.index(page)
            prev_page = flat[i - 1] if i > 0 else None
            next_page = flat[i + 1] if i + 1 < len(flat) else None
        updated = page.updated
        template = env.get_template(ctx.get("template") or f"{page.layout}.html")
        root = rel(page.url, "")
        rendered = template.render(
            page=page, body=body, toc=toc(body), groups=groups, root=root, rel=lambda u: rel(page.url, u),
            canonical=site_url(page.url), version=site.version, play=PLAY, apk=APK, maven=MAVEN, repo=REPO,
            updated=fmt_date(updated), updated_iso=updated, prev_page=prev_page, next_page=next_page,
            og_image=site_url(f"og/{og_name(page)}.png"), current=page.url, index=index,
            source_links=[(s, f"{REPO}/blob/main/{s}") for s in page.sources if not s.startswith("site/")],
            bench_date=site.results["meta"]["date"], **ctx)
        target = out / page.url / "index.html"
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(rendered)
        (out / page.url / "index.md").write_text(markdown_copy(page, links))
    return links


def markdown_copy(page, links):
    text = f"# {page.title}\n\n{strip_comments(page.markdown).strip()}\n"
    source = page.sources[0] if page.sources else "README.md"

    def absolute(m):
        label, url = m.groups()
        resolved = links.resolve(url, source, page)
        if not re.match(r"^[a-z]+:", resolved):
            resolved = urljoin(site_url(page.url), resolved)
        return f"[{label}]({resolved})"
    return re.sub(r"(?<!!)\[([^\]]+)\]\(([^)\s]+)\)", absolute, text)


def fmt_date(iso):
    if not iso:
        return None
    d = datetime.date.fromisoformat(iso)
    return f"{d.day} {d.strftime('%b')} {d.year}"


def og_name(page):
    return (page.url.strip("/").replace("/", "-") or "home")


def write_404(site, out):
    env = templates()
    root = urlsplit(BASE_URL).path
    page = Page("404/", "Page not found", "This page doesn't exist.", "page")
    (out / "404.html").write_text(env.get_template("404.html").render(
        page=page, root=root, rel=lambda u: root + u, canonical=BASE_URL, og_image=site_url("og/home.png"),
        current="404/", repo=REPO, play=PLAY, maven=MAVEN, version=site.version, groups=nav_groups(site)))


def write_touch_icon(out):
    """The icon a phone puts on its home screen: the app's glowing llama on the dark canvas, 180px square."""
    from PIL import Image
    icon = Image.new("RGB", (180, 180), (11, 11, 12))
    logo = Image.open(ROOT / "demo/designsystem/src/main/res/drawable-nodpi/logo_llama_glow.webp").convert("RGBA")
    logo = logo.resize((150, 150), Image.LANCZOS)
    icon.paste(logo, (15, 15), logo)
    icon.save(out / "apple-touch-icon.png", optimize=True)


def write_extras(site, out):
    urls = [site_url(p.url) for p in site.pages]
    (out / "sitemap.xml").write_text(
        '<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n'
        + "".join(f"  <url><loc>{u}</loc>" + (f"<lastmod>{p.updated}</lastmod>" if p.updated else "") + "</url>\n"
                  for u, p in zip(urls, site.pages)) + "</urlset>\n")
    (out / "robots.txt").write_text(f"User-agent: *\nAllow: /\n\nSitemap: {site_url('sitemap.xml')}\n")
    headline, lede = site.pitch()
    lines = [f"# Llama Bro", "", f"> {headline} {lede}", "",
             f"Llama Bro is an Android SDK (Kotlin, Maven Central `io.github.whyisitworking:llamabro:{site.version}`) "
             "that runs llama.cpp's llama-server core in-process. Each page below is also served as Markdown.", ""]
    for title, group in (("Docs", "doc"), ("About", "page")):
        lines.append(f"## {title}")
        lines.append("")
        for p in site.pages:
            if p.layout == group:
                lines.append(f"- [{p.title}]({site_url(p.url)}index.md): {p.description}")
        lines.append("")
    (out / "llms.txt").write_text("\n".join(lines))
    (out / ".nojekyll").write_text("")


def copy_static(site, out):
    shutil.copytree(SITE / "static", out / "static", dirs_exist_ok=True)
    for path in sorted(site.assets | {"assets/readme/story-light.svg", "assets/readme/story-dark.svg",
                                      "demo/designsystem/src/main/res/drawable-nodpi/logo_llama_glow.webp"}
                       | {f"assets/readme/demo-{n}{s}.webp" for n in ("documents", "photo", "thinking", "voice",
                                                                    "npu", "server") for s in ("", "-light")}):
        target = out / path
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(ROOT / path, target)


def check_output(site, out, links):
    problems = list(links.problems)
    pages = {p.url: ids_in((out / p.url / "index.html").read_text()) for p in site.pages}
    for page in site.pages:
        text = (out / page.url / "index.html").read_text()
        if "<!--" in text:
            problems.append(f"/{page.url}: an HTML comment or a bench: or size: marker is left in the page")
        copy = (out / page.url / "index.md").read_text()
        for url in re.findall(r"\]\((" + re.escape(BASE_URL) + r"[^)\s]*)\)", copy):
            parts = urlsplit(url[len(BASE_URL):])
            key = parts.path
            if key not in pages and not (out / key).is_file():
                problems.append(f"/{page.url}index.md: links to {url}, which is no page")
            elif parts.fragment and key in pages and parts.fragment not in pages[key]:
                problems.append(f"/{page.url}index.md: links to {url}, whose page has no #{parts.fragment}")
    root = urlsplit(BASE_URL).path
    for attr, url in LINK_ATTR.findall((out / "404.html").read_text()):
        if url.startswith(root):
            key = urlsplit(url[len(root):]).path
            if key not in pages and not (out / key).is_file():
                problems.append(f"/404.html: links to {url}, which is no page")
        for attr, url in LINK_ATTR.findall(text):
            for one in ([u.strip().split()[0] for u in url.split(",")] if attr == "srcset" else [url]):
                one = html.unescape(one)
                if not one or re.match(r"^[a-z]+:", one) or one.startswith("//"):
                    continue
                parts = urlsplit(one)
                target = posix_normpath(posix_join(page.url or ".", parts.path)) if parts.path else page.url.rstrip("/")
                target = "" if target == "." else target
                if parts.path.endswith("/") or parts.path in ("", "./") or (out / target).is_dir():
                    key = (target + "/") if target else ""
                    if key not in pages:
                        problems.append(f"/{page.url}: links to {one}, which is no page")
                    elif parts.fragment and parts.fragment not in pages[key]:
                        problems.append(f"/{page.url}: links to {one}, whose page has no #{parts.fragment}")
                elif not (out / target).exists():
                    problems.append(f"/{page.url}: links to {one}, which the site doesn't carry")
    for path in sorted(CONTENT.glob("*.md")):
        try:
            bench.check_readme(path, ROOT / "research/bench/results.json")
        except SystemExit as e:
            if e.code:
                problems.append(f"site/content/{path.name}: a benchmark number differs from the run")
    for section in set(site.readme_sections) - README_PLACED - README_ON_GITHUB:
        problems.append(f"README.md: '## {section}' is placed nowhere; add it to README_PLACED or README_ON_GITHUB")
    for problem in problems:
        print(f"site: {problem}", file=sys.stderr)
    return problems


def build(out, check=False, og=True):
    import charts
    import og_images
    site = Site()
    perf = build_pages(site)
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)
    links = write(site, out, charts.performance(site.results, bench))
    copy_static(site, out)
    write_fonts(out)
    write_extras(site, out)
    write_touch_icon(out)
    write_404(site, out)
    if og:
        og_images.write(site, out, og_name)
    problems = check_output(site, out, links) if check else []
    print(f"site: {len(site.pages)} pages in {out}" + (f", {len(problems)} problems" if check else ""))
    return 1 if problems else 0


def main():
    sys.path.insert(0, str(SITE))
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", type=Path, default=SITE / "_site")
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--no-og", action="store_true", help="skip the social images, for a faster local build")
    args = parser.parse_args()
    if args.check:
        with tempfile.TemporaryDirectory() as tmp:
            sys.exit(build(Path(tmp) / "site", check=True, og=False))
    sys.exit(build(args.out, og=not args.no_og))


if __name__ == "__main__":
    main()
