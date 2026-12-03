#!/usr/bin/env python3
"""Checks that every tag and label the real-model journey looks for still exists in the app.

The journey runs only on the phone, so a renamed tag or a reworded label would otherwise show up only there, one step
at a time. This runs on the host: each `tag="…"` the journey passes must be a test tag in the app or its design
system; each label matched exactly (`exact=True`) must be a whole string in their sources or string resources, or fit a
template ("Switched to $name"); each label matched as a substring must appear in one. Labels drawn by Android itself,
not the app, are listed in SYSTEM.

Usage: names_check.py [JOURNEY]   (default: real_model_e2e.py beside this file)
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


def app_strings():
    """The app's strings: each fixed part of a literal or string resource ("Switched to " of "Switched to $name"), the
    templates as patterns with a gap for each value, and its test tags."""
    sources = [
        Path(f).read_text()
        for pattern in ("demo/app/src/main/**/*.kt", "demo/designsystem/src/main/**/*.kt")
        for f in glob.glob(str(ROOT / pattern), recursive=True)
    ]
    strings = []
    for text in sources:
        strings += [lit.replace("\\u00A0", NBSP) for lit in re.findall(r'"((?:[^"\\]|\\.)*)"', text)]
    for f in glob.glob(str(ROOT / "demo/*/src/main/res/values/strings.xml")):
        for value in re.findall(r">([^<]*)</string>", Path(f).read_text()):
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


def found(value: str, exact: bool, literals: set, templates: list) -> bool:
    if any(t.fullmatch(value) for t in templates):
        return True
    if exact:
        return value in literals
    return any(value.lower() in lit.lower() for lit in literals)


def main():
    journey = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).with_name("real_model_e2e.py")
    literals, templates, tags = app_strings()
    missing = []
    for line, kind, value, exact in looked_for(journey):
        if kind == "tag":
            ok = value in tags
        else:
            ok = value in SYSTEM or found(value, exact, literals, templates)
        if not ok:
            how = "test tag" if kind == "tag" else ("whole label" if exact else "label")
            missing.append(f"{journey.name}:{line}: no {how} {value!r} in the app")
    for m in missing:
        print(m)
    print(f"names_check: {'FAIL' if missing else 'PASS'} ({len(missing)} missing)")
    return 1 if missing else 0


if __name__ == "__main__":
    sys.exit(main())
