#!/usr/bin/env python3
"""Checks that every tag and label the real-model journey, or the Macrobenchmarks, look for still exists in the app.

The journey runs only on the phone, so a renamed tag or a reworded label would otherwise show up only there, one step
at a time. This runs on the host: each `tag="…"` the journey passes must be a test tag in the app or its design
system; each label matched exactly (`exact=True`) must be a whole string in their sources or string resources, or fit a
template ("Switched to $name"); each label matched as a substring must appear in one. Labels drawn by Android itself,
not the app, are listed in SYSTEM.

The Macrobenchmarks (`--kotlin DIR`, Kotlin) run only on the phone too, and drifted once: the model sheet's waited for
"Advanced" after D252 removed it. Each `By.res(…)` they pass must be a test tag, each `By.text(…)` a whole label and
each `By.desc(…)` a label, a constant (`const val NAME = "…"`) standing for its value; the benchmark build's own
sources (its seeded chats) count as the app's.

Usage: names_check.py [JOURNEY]   (default: real_model_e2e.py beside this file)
       names_check.py --kotlin DIR
"""
import ast
import glob
import html
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
# drawn by Android, not by the app: the photo picker's items and its Done, and a bottom sheet's drag handle
SYSTEM = {"Photo taken on", "Done", "Close sheet"}
# a value put into a string: Kotlin's ${…} and $name, and a string resource's %1$s
HOLE = re.compile(r"\$\{[^}]*\}|\$[A-Za-z_][A-Za-z0-9_.]*|%\d*\$?[sd]")
NBSP = " "
# a template whose fixed text says little ("Get $quant") would fit almost any label: those aren't used
TEMPLATE_TEXT = 8


APP_SOURCES = ("demo/app/src/main/**/*.kt", "demo/designsystem/src/main/**/*.kt")
# a line that is only a comment: a KDoc or block comment's line, or a // comment
COMMENT = re.compile(r"\s*(\*|/\*|//)")
# the build the Macrobenchmarks drive adds its own sources: the chats it seeds
BENCHMARK_APP_SOURCES = APP_SOURCES + ("demo/app/src/benchmark/**/*.kt",)


def app_strings(patterns=APP_SOURCES):
    """The app's strings: each fixed part of a literal or string resource ("Switched to " of "Switched to $name"), the
    templates as patterns with a gap for each value, and its test tags."""
    # what a screen can show: not the design system's gallery samples, nor a comment's quoted words ("Basic" /
    # "Advanced" lived on in both after D252 took them off the card)
    sources = [
        "\n".join(line for line in Path(f).read_text().splitlines() if not COMMENT.match(line))
        for pattern in patterns
        for f in glob.glob(str(ROOT / pattern), recursive=True)
        if "/samples/" not in f
    ]
    strings = []
    for text in sources:
        strings += [lit.replace("\\u00A0", NBSP) for lit in re.findall(r'"((?:[^"\\]|\\.)*)"', text)]
    # every English string file, one per area since the app's words became resources (D264), plurals' forms included
    for f in glob.glob(str(ROOT / "demo/*/src/main/res/values/strings*.xml")):
        for value in re.findall(r">([^<]*)</(?:string|item)>", Path(f).read_text()):
            strings.append(html.unescape(value).replace("\\u00A0", NBSP).replace("\\'", "'"))
    literals, templates = set(), []
    for lit in strings:
        parts = HOLE.split(lit)
        literals.update(part for part in parts if part.strip())
        if len(parts) > 1 and len("".join(parts).strip()) >= TEMPLATE_TEXT:
            templates.append(re.compile(".+".join(map(re.escape, parts)), re.S))
    whole = "\n".join(sources)
    # a test tag is set with testTag("…"), or handed to a component that sets it (ReplyLayout(…, "reply_message", …),
    # MenuItem(…, tag = "…"))
    tags = set(re.findall(r'testTag\(\s*"([^"]+)"', whole)) | set(re.findall(r'\btag\s*=\s*"([^"]+)"', whole))
    tags |= {lit for lit in literals if re.fullmatch(r"[a-z]+(_[a-z]+)+", lit) and f'"{lit}"' in whole}
    return literals, templates, tags


def looked_for(journey: Path):
    """Each (line, kind, value, exact) the journey's calls look for: kind is tag, text or desc."""
    for call in ast.walk(ast.parse(journey.read_text())):
        if not isinstance(call, ast.Call):
            continue
        kw = {k.arg: k.value for k in call.keywords if k.arg}
        exact = isinstance(kw.get("exact"), ast.Constant) and kw["exact"].value is True
        name = call.func.attr if isinstance(call.func, ast.Attribute) else getattr(call.func, "id", "")
        for kind in ("tag", "text", "desc"):
            value = kw.get(kind)
            if isinstance(value, ast.Constant) and isinstance(value.value, str):
                yield call.lineno, kind, value.value, exact
        # tap_text("…") and tap_desc("…") name their label first
        if name in ("tap_text", "tap_desc") and call.args and isinstance(call.args[0], ast.Constant):
            yield call.lineno, name[4:], call.args[0].value, exact


KOTLIN_LOOK = re.compile(r'By\.(res|text|desc)\(\s*("(?:[^"\\]|\\.)*"|[A-Z][A-Z0-9_]*)\s*\)')
KOTLIN_CONST = re.compile(r'const val ([A-Z][A-Z0-9_]*)\s*=\s*"((?:[^"\\]|\\.)*)"')


def looked_for_kotlin(folder: Path):
    """Each (file:line, kind, value, exact) the Kotlin under [folder] looks for with UiAutomator's By: a resource id is
    a tag, a text a whole label, a description a label. A name that is no constant of the folder (a parameter) is
    skipped: its callers pass the literal, which is read where it is written."""
    files = sorted(folder.rglob("*.kt"))
    consts = {}
    for f in files:
        consts.update(KOTLIN_CONST.findall(f.read_text()))
    for f in files:
        for number, line in enumerate(f.read_text().splitlines(), 1):
            for kind, arg in KOTLIN_LOOK.findall(line):
                value = arg[1:-1] if arg.startswith('"') else consts.get(arg)
                if value is None:
                    continue
                value = value.replace("\\u00A0", NBSP)
                yield f"{f.name}:{number}", {"res": "tag", "text": "text", "desc": "desc"}[kind], value, kind == "text"
            # a helper that takes a resource id and clicks it (clickWhenReady("layout_sidebar"))
            for arg in re.findall(r'clickWhenReady\(\s*"([^"]+)"\s*\)', line):
                yield f"{f.name}:{number}", "tag", arg, True


def found(value: str, exact: bool, literals: set, templates: list) -> bool:
    if any(t.fullmatch(value) for t in templates):
        return True
    if exact:
        return value in literals
    return any(value.lower() in lit.lower() for lit in literals)


def main():
    if len(sys.argv) > 2 and sys.argv[1] == "--kotlin":
        literals, templates, tags = app_strings(BENCHMARK_APP_SOURCES)
        looks = looked_for_kotlin(Path(sys.argv[2]))
    else:
        journey = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).with_name("real_model_e2e.py")
        literals, templates, tags = app_strings()
        looks = ((f"{journey.name}:{line}", kind, value, exact) for line, kind, value, exact in looked_for(journey))
    missing = []
    for where, kind, value, exact in looks:
        if kind == "tag":
            ok = value in tags
        else:
            ok = value in SYSTEM or found(value, exact, literals, templates)
        if not ok:
            how = "test tag" if kind == "tag" else ("whole label" if exact else "label")
            missing.append(f"{where}: no {how} {value!r} in the app")
    for m in missing:
        print(m)
    print(f"names_check: {'FAIL' if missing else 'PASS'} ({len(missing)} missing)")
    return 1 if missing else 0


if __name__ == "__main__":
    sys.exit(main())
